"""CRUD recipes composed from catalog products; nutrition is calculated server-side."""
from typing import Annotated

from fastapi import APIRouter, Depends, HTTPException, Response, status
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.db import get_db
from app.security import CurrentUser
from app.models import Product, Recipe, RecipeIngredient
from app.schemas import RecipeCreate, RecipeIngredientCreate, RecipeRead, RecipeUpdate

router = APIRouter(prefix='/api/recipes', tags=['Recipes'])
DbSession = Annotated[Session, Depends(get_db)]


def _ingredients(db: Session, items: list[RecipeIngredientCreate], user: CurrentUser) -> list[RecipeIngredient]:
    snapshots = []
    for index, item in enumerate(items):
        product = db.scalar(select(Product).where(Product.id == item.product_id, Product.user_id == user.id))
        if product is None:
            raise HTTPException(status_code=404, detail=f'Продукт {item.product_id} не знайдено')
        snapshots.append(RecipeIngredient(
            position=index, product_id=product.id, name=product.name, grams=item.grams,
            calories_per_100g=product.calories_per_100g,
            protein_per_100g=product.protein_per_100g,
            fat_per_100g=product.fat_per_100g,
            carbs_per_100g=product.carbs_per_100g,
        ))
    return snapshots


def _read(recipe: Recipe) -> RecipeRead:
    ingredients = recipe.ingredients
    grams = sum(i.grams for i in ingredients) / recipe.servings

    def total(field: str) -> float:
        return sum(getattr(i, field) * i.grams / 100 for i in ingredients) / recipe.servings

    return RecipeRead(
        id=recipe.id, name=recipe.name, description=recipe.description,
        prep_minutes=recipe.prep_minutes, servings=recipe.servings,
        ingredients=ingredients,
        grams=round(grams, 1), calories=round(total('calories_per_100g')),
        protein=round(total('protein_per_100g'), 1), fat=round(total('fat_per_100g'), 1),
        carbs=round(total('carbs_per_100g'), 1), created_at=recipe.created_at,
    )


@router.get('', response_model=list[RecipeRead])
def list_recipes(db: DbSession, user: CurrentUser):
    return [_read(r) for r in db.scalars(select(Recipe).where(Recipe.user_id == user.id).order_by(Recipe.name, Recipe.id)).all()]


@router.post('', response_model=RecipeRead, status_code=status.HTTP_201_CREATED)
def create_recipe(data: RecipeCreate, db: DbSession, user: CurrentUser):
    recipe = Recipe(user_id=user.id, name=data.name, description=data.description,
                    prep_minutes=data.prep_minutes, servings=data.servings)
    recipe.ingredients = _ingredients(db, data.ingredients, user)
    db.add(recipe)
    db.commit()
    db.refresh(recipe)
    return _read(recipe)


@router.get('/{recipe_id}', response_model=RecipeRead)
def get_recipe(recipe_id: str, db: DbSession, user: CurrentUser):
    recipe = db.scalar(select(Recipe).where(Recipe.id == recipe_id, Recipe.user_id == user.id))
    if recipe is None:
        raise HTTPException(status_code=404, detail='Рецепт не знайдено')
    return _read(recipe)


@router.patch('/{recipe_id}', response_model=RecipeRead)
def update_recipe(recipe_id: str, data: RecipeUpdate, db: DbSession, user: CurrentUser):
    recipe = db.scalar(select(Recipe).where(Recipe.id == recipe_id, Recipe.user_id == user.id))
    if recipe is None:
        raise HTTPException(status_code=404, detail='Рецепт не знайдено')
    changes = data.model_dump(exclude_unset=True)
    if any(value is None for value in changes.values()):
        raise HTTPException(status_code=422, detail='Поля не можуть мати значення null')
    if 'ingredients' in changes:
        recipe.ingredients = _ingredients(db, data.ingredients or [], user)
    for field in ('name', 'description', 'prep_minutes', 'servings'):
        if field in changes:
            setattr(recipe, field, changes[field])
    db.commit()
    db.refresh(recipe)
    return _read(recipe)


@router.delete('/{recipe_id}', status_code=status.HTTP_204_NO_CONTENT)
def delete_recipe(recipe_id: str, db: DbSession, user: CurrentUser):
    recipe = db.scalar(select(Recipe).where(Recipe.id == recipe_id, Recipe.user_id == user.id))
    if recipe is None:
        raise HTTPException(status_code=404, detail='Рецепт не знайдено')
    db.delete(recipe)
    db.commit()
    return Response(status_code=status.HTTP_204_NO_CONTENT)
