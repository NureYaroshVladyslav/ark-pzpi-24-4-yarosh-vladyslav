"""Product catalog CRUD routes."""
from typing import Annotated

from fastapi import APIRouter, Depends, HTTPException, Query, Response, status
from sqlalchemy import select, update
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.db import get_db
from app.security import CurrentUser
from app.models import Product, User
from app.schemas import (Barcode, CatalogVersionRead, ProductCategoryRead, ProductCreate, ProductRead,
                         ProductUpdate, ProductValueSource)
from app.product_categories import CATEGORY_LABELS, ProductCategory

router = APIRouter(prefix="/api/products", tags=["Products"])
DbSession = Annotated[Session, Depends(get_db)]


def _bump_catalog_version(db: Session, user_id: str) -> None:
    # SQL-side increment prevents lost increments from concurrent writes.
    # Part of the same transaction as the product write; rollback reverts both.
    db.execute(update(User).where(User.id == user_id).values(
        catalog_version=User.catalog_version + 1
    ).execution_options(synchronize_session=False))


def _commit_product(db: Session, *, user_id: str, barcode: str | None,
                    product_id: str | None = None, changed: bool = True) -> None:
    """Translate a duplicate barcode (including concurrent writes) to HTTP 409."""
    try:
        if changed:
            db.flush()
            _bump_catalog_version(db, user_id)
        db.commit()
    except IntegrityError:
        db.rollback()
        if barcode is not None:
            statement = select(Product.id).where(
                Product.user_id == user_id, Product.barcode == barcode
            )
            if product_id is not None:
                statement = statement.where(Product.id != product_id)
            if db.scalar(statement) is not None:
                raise HTTPException(
                    status_code=409,
                    detail="Продукт із таким штрихкодом уже існує у вашому каталозі",
                )
        raise


@router.get("", response_model=list[ProductRead])
def list_products(
    db: DbSession, user: CurrentUser,
    category: ProductCategory | None = None,
    value_source: Annotated[list[ProductValueSource] | None, Query()] = None,
    q: Annotated[str | None, Query(max_length=160)] = None,
):
    statement = select(Product).where(Product.user_id == user.id)
    if category is not None:
        statement = statement.where(Product.category == category)
    if value_source:
        statement = statement.where(Product.value_source.in_(value_source))
    products = db.scalars(statement.order_by(Product.name, Product.id)).all()
    # The existing API returns an unpaginated catalog. Casefold keeps Unicode
    # search consistent on SQLite and PostgreSQL, including Ukrainian text.
    needle = (q or '').strip().casefold()
    if needle:
        products = [product for product in products if
                    needle in product.name.casefold() or needle in (product.barcode or '')]
    return products


@router.get("/version", response_model=CatalogVersionRead)
def get_catalog_version(db: DbSession, user: CurrentUser, response: Response):
    response.headers["Cache-Control"] = "no-store"
    version = db.scalar(select(User.catalog_version).where(User.id == user.id))
    return CatalogVersionRead(version=version)


@router.get("/categories", response_model=list[ProductCategoryRead])
def list_categories(user: CurrentUser):
    return [{"code": code, "label": label} for code, label in CATEGORY_LABELS.items()]


@router.post("", status_code=status.HTTP_201_CREATED, response_model=ProductRead)
def create_product(data: ProductCreate, db: DbSession, user: CurrentUser):
    product = Product(user_id=user.id, **data.model_dump())
    db.add(product)
    _commit_product(db, user_id=user.id, barcode=product.barcode)
    db.refresh(product)
    return product


@router.get("/barcode/{barcode}", response_model=ProductRead)
def get_product_by_barcode(barcode: Barcode, db: DbSession, user: CurrentUser):
    product = db.scalar(select(Product).where(
        Product.user_id == user.id, Product.barcode == barcode
    ))
    if product is None:
        raise HTTPException(status_code=404, detail="Продукт із таким штрихкодом не знайдено")
    return product


@router.get("/{product_id}", response_model=ProductRead)
def get_product(product_id: str, db: DbSession, user: CurrentUser):
    product = db.scalar(select(Product).where(Product.id == product_id, Product.user_id == user.id))
    if product is None:
        raise HTTPException(status_code=404, detail="Продукт не найден")
    return product


@router.patch("/{product_id}", response_model=ProductRead)
def update_product(product_id: str, data: ProductUpdate, db: DbSession, user: CurrentUser):
    product = db.scalar(select(Product).where(Product.id == product_id, Product.user_id == user.id).with_for_update())
    if product is None:
        raise HTTPException(status_code=404, detail="Продукт не найден")
    changes = data.model_dump(exclude_unset=True)
    value_fields = {"calories_per_100g", "protein_per_100g", "fat_per_100g", "carbs_per_100g"}
    required = {"name", "value_source", "category"} | value_fields
    if any(key in required and value is None for key, value in changes.items()):
        raise HTTPException(status_code=422, detail="Обязательное поле не может быть null")
    # A legacy client can edit values without declaring their new origin.
    # Do not retain an earlier provenance label for such edits.
    if "value_source" not in changes and any(
        key in changes and changes[key] != getattr(product, key) for key in value_fields
    ):
        changes["value_source"] = "unknown"
    changed = any(getattr(product, key) != value for key, value in changes.items())
    for key, value in changes.items():
        setattr(product, key, value)
    _commit_product(db, user_id=user.id, barcode=product.barcode,
                    product_id=product_id, changed=changed)
    db.refresh(product)
    return product


@router.delete("/{product_id}", status_code=status.HTTP_204_NO_CONTENT)
def delete_product(product_id: str, db: DbSession, user: CurrentUser):
    product = db.scalar(select(Product).where(Product.id == product_id, Product.user_id == user.id).with_for_update())
    if product is None:
        raise HTTPException(status_code=404, detail="Продукт не найден")
    db.delete(product)
    _commit_product(db, user_id=user.id, barcode=product.barcode, product_id=product_id)
    return Response(status_code=status.HTTP_204_NO_CONTENT)
