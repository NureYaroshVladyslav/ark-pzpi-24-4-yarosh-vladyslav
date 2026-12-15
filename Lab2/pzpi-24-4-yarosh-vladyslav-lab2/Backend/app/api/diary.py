"""Diary CRUD. All nutrition is computed from server-side product or recipe snapshots."""
from datetime import date as DateType
from typing import Annotated, Callable
from uuid import UUID
import hashlib
import json

from fastapi import APIRouter, Depends, Header, HTTPException, Response, status
from sqlalchemy import select
from sqlalchemy.orm import Session
from sqlalchemy.orm.exc import StaleDataError
from sqlalchemy.exc import IntegrityError

from app.db import get_db
from app.security import CurrentUser
from app.models import DiaryEntry, DiaryOperation, Product, WeightMeasurement
from app.schemas import DiaryEntryCreate, DiaryEntryRead, DiaryEntryUpdate

router = APIRouter(prefix="/api/diary/entries", tags=["Diary"])
DbSession = Annotated[Session, Depends(get_db)]

IdempotencyKey = Annotated[UUID | None, Header(alias="Idempotency-Key")]
ExpectedVersion = Annotated[int | None, Header(alias="X-Expected-Version", ge=1, le=2147483647)]


def _version_conflict(entry: DiaryEntry | None) -> HTTPException:
    return HTTPException(status_code=409, detail={
        "code": "DIARY_VERSION_CONFLICT",
        "message": "Запис було змінено або видалено. Оновіть дані перед повторною спробою.",
        "current": DiaryEntryRead.model_validate(entry).model_dump(mode="json") if entry else None,
    })


def _check_version(entry: DiaryEntry, expected: int | None):
    if expected is not None and entry.version != expected:
        raise _version_conflict(entry)



def _owned_entry(db: Session, entry_id: str, user_id: str) -> DiaryEntry | None:
    return db.scalar(select(DiaryEntry).where(
        DiaryEntry.id == entry_id, DiaryEntry.user_id == user_id
    ))


def _run_mutation(
    db: Session, user_id: str, key: UUID | None, method: str,
    entry_id: str | None, payload: dict | None,
    action: Callable[[], DiaryEntry | None],
    expected_version: int | None = None,
):
    """Reserve a key and commit the mutation in the same transaction.

    Replays never repeat a mutation. POST/PATCH return the current owned record
    (410 if it was subsequently deleted); DELETE replays return 204.
    """
    receipt = None
    if key is not None:
        try:
            request_parts = [method, entry_id, payload]
            if expected_version is not None:
                request_parts.append(expected_version)
            canonical = json.dumps(request_parts, sort_keys=True,
                                   separators=(",", ":"), allow_nan=False)
        except ValueError:
            raise HTTPException(status_code=422, detail="Некоректні числові значення")
        fingerprint = hashlib.sha256(canonical.encode("utf-8")).hexdigest()
        identity = (user_id, str(key))

        def replay(existing: DiaryOperation):
            if existing.fingerprint != fingerprint:
                raise HTTPException(status_code=409, detail="Ключ операції вже використано для іншого запиту")
            if method == "DELETE":
                return Response(status_code=status.HTTP_204_NO_CONTENT)
            entry = _owned_entry(db, existing.entry_id, user_id)
            if entry is None:
                raise HTTPException(status_code=410, detail="Запис уже видалено")
            return DiaryEntryRead.model_validate(entry)

        existing = db.get(DiaryOperation, identity)
        if existing is not None:
            return replay(existing)
        receipt = DiaryOperation(user_id=user_id, operation_id=str(key), fingerprint=fingerprint)
        db.add(receipt)
        try:
            # The composite primary key serializes concurrent uses of the same key.
            db.flush()
        except IntegrityError:
            db.rollback()
            existing = db.get(DiaryOperation, identity)
            if existing is None:
                raise
            return replay(existing)

    try:
        entry = action()
        if entry is not None:
            db.flush()
            db.refresh(entry)
            result = DiaryEntryRead.model_validate(entry)
            if receipt is not None:
                receipt.entry_id = entry.id
        else:
            result = Response(status_code=status.HTTP_204_NO_CONTENT)
            if receipt is not None:
                receipt.entry_id = entry_id
        db.commit()
        return result
    except StaleDataError:
        db.rollback()
        current = _owned_entry(db, entry_id, user_id) if entry_id is not None else None
        raise _version_conflict(current) from None
    except Exception:
        db.rollback()
        raise


def _get_product_or_404(db: Session, product_id: str, user: CurrentUser) -> Product:
    product = db.scalar(select(Product).where(Product.id == product_id, Product.user_id == user.id))
    if product is None:
        raise HTTPException(status_code=404, detail="Продукт не знайдено в каталозі")
    return product


def _snapshot(entry: DiaryEntry, product: Product | object):
    entry.name = product.name
    for field in ("calories_per_100g", "protein_per_100g", "fat_per_100g", "carbs_per_100g"):
        setattr(entry, field, getattr(product, field))


@router.get("", response_model=list[DiaryEntryRead])
def list_entries(db: DbSession, user: CurrentUser, date: DateType | None = None):
    statement = select(DiaryEntry).where(DiaryEntry.user_id == user.id)
    if date is not None:
        statement = statement.where(DiaryEntry.date == date)
    return db.scalars(statement.order_by(DiaryEntry.date.desc(), DiaryEntry.created_at, DiaryEntry.id)).all()


@router.post("", status_code=status.HTTP_201_CREATED, response_model=DiaryEntryRead)
def create_entry(data: DiaryEntryCreate, db: DbSession, user: CurrentUser,
                 idempotency_key: IdempotencyKey = None):
    def action():
        product = _get_product_or_404(db, data.product_id, user) if data.product_id is not None else data.custom_product
        assert product is not None
        entry = DiaryEntry(user_id=user.id, product_id=data.product_id, date=data.date, meal=data.meal, grams=data.grams)
        if data.measurement_id is not None:
            measurement = db.scalar(select(WeightMeasurement).where(
                WeightMeasurement.id == str(data.measurement_id),
                WeightMeasurement.user_id == user.id,
            ))
            if measurement is None:
                raise HTTPException(404, "Вимірювання не знайдено")
            if measurement.source != "esp32":
                raise HTTPException(422, "Симуляція не може бути записом щоденника")
            if measurement.mass_grams != data.grams:
                raise HTTPException(422, "Маса не відповідає зважуванню")
            if db.scalar(select(DiaryEntry.id).where(DiaryEntry.measurement_id == measurement.id)) is not None:
                raise HTTPException(409, "Зважування вже пов’язане із записом")
            entry.measurement_id = measurement.id
            entry.measurement_source = measurement.source
            entry.grams = measurement.mass_grams
        _snapshot(entry, product)
        db.add(entry)
        return entry

    payload = data.model_dump(mode="json")
    # Preserve the fingerprint of requests issued before this schema change.
    if data.measurement_id is None:
        payload.pop("measurement_id")
    try:
        return _run_mutation(db, user.id, idempotency_key, "POST", None, payload, action)
    except IntegrityError:
        # The unique index protects against concurrent different operation keys.
        if data.measurement_id is not None and db.scalar(select(DiaryEntry.id).where(
            DiaryEntry.measurement_id == str(data.measurement_id), DiaryEntry.user_id == user.id
        )) is not None:
            raise HTTPException(409, "Зважування вже пов’язане із записом") from None
        raise


@router.get("/{entry_id}", response_model=DiaryEntryRead)
def get_entry(entry_id: str, db: DbSession, user: CurrentUser):
    entry = db.scalar(select(DiaryEntry).where(DiaryEntry.id == entry_id, DiaryEntry.user_id == user.id))
    if entry is None:
        raise HTTPException(status_code=404, detail="Запис щоденника не знайдено")
    return entry


@router.patch("/{entry_id}", response_model=DiaryEntryRead)
def update_entry(entry_id: str, data: DiaryEntryUpdate, db: DbSession, user: CurrentUser,
                 idempotency_key: IdempotencyKey = None, expected_version: ExpectedVersion = None):
    changes = data.model_dump(exclude_unset=True)

    def action():
        entry = _owned_entry(db, entry_id, user.id)
        if entry is None:
            raise HTTPException(status_code=404, detail="Запис щоденника не знайдено")
        _check_version(entry, expected_version)
        if any(value is None for value in changes.values()):
            raise HTTPException(status_code=422, detail="Передані поля не можуть бути null")
        # Manual edits to mass or product detach provenance; date/meal edits retain it.
        if (("grams" in changes and changes["grams"] != entry.grams)
                or ("product_id" in changes and changes["product_id"] != entry.product_id)):
            entry.measurement_id = None
            entry.measurement_source = None
        if "product_id" in changes:
            new_product = _get_product_or_404(db, changes["product_id"], user)
            entry.product_id = new_product.id
            _snapshot(entry, new_product)
        for field in ("date", "meal", "grams"):
            if field in changes:
                setattr(entry, field, changes[field])
        # Force a version advance even for a no-op PATCH. SQLAlchemy checks
        # the previous version in the UPDATE predicate.
        entry.version += 1
        return entry

    return _run_mutation(db, user.id, idempotency_key, "PATCH", entry_id,
                         data.model_dump(mode="json", exclude_unset=True), action, expected_version)


@router.delete("/{entry_id}", status_code=status.HTTP_204_NO_CONTENT)
def delete_entry(entry_id: str, db: DbSession, user: CurrentUser,
                 idempotency_key: IdempotencyKey = None, expected_version: ExpectedVersion = None):
    def action():
        entry = _owned_entry(db, entry_id, user.id)
        if entry is None:
            raise HTTPException(status_code=404, detail="Запис щоденника не знайдено")
        _check_version(entry, expected_version)
        db.delete(entry)
        return None

    return _run_mutation(db, user.id, idempotency_key, "DELETE", entry_id, None, action, expected_version)
