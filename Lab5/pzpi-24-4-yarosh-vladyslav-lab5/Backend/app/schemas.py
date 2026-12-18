"""API request/response schemas."""
from datetime import datetime
from typing import Annotated, Literal
from uuid import UUID

from pydantic import BaseModel, ConfigDict, Field, StringConstraints, field_validator
from app.product_categories import ProductCategory, DEFAULT_PRODUCT_CATEGORY


# Store barcodes as strings to preserve leading zeros.
# Accept GTIN-8, UPC-A (12), EAN-13 and GTIN-14 by format.
Barcode = Annotated[str, StringConstraints(
    strip_whitespace=True,
    pattern=r"^(?:[0-9]{8}|[0-9]{12}|[0-9]{13}|[0-9]{14})$",
)]


class ProductBase(BaseModel):
    name: str = Field(min_length=1, max_length=160)
    brand: str | None = Field(default=None, max_length=160)
    calories_per_100g: float = Field(ge=0)
    protein_per_100g: float = Field(ge=0)
    fat_per_100g: float = Field(ge=0)
    carbs_per_100g: float = Field(ge=0)

    @field_validator("name")
    @classmethod
    def valid_name(cls, value: str) -> str:
        value = value.strip()
        if not value:
            raise ValueError("Название продукта не может быть пустым")
        return value


ProductValueSource = Literal["unknown", "manual", "ocr_reviewed"]


class ProductCategoryRead(BaseModel):
    code: ProductCategory
    label: str


class ProductCreate(ProductBase):
    category: ProductCategory = DEFAULT_PRODUCT_CATEGORY
    barcode: Barcode | None = None
    value_source: ProductValueSource = Field(
        default="unknown", description="Client-declared origin of catalog values, not verified evidence."
    )


class ProductUpdate(BaseModel):
    category: ProductCategory | None = None
    barcode: Barcode | None = None
    value_source: ProductValueSource | None = None
    name: str | None = Field(default=None, min_length=1, max_length=160)
    brand: str | None = Field(default=None, max_length=160)
    calories_per_100g: float | None = Field(default=None, ge=0)
    protein_per_100g: float | None = Field(default=None, ge=0)
    fat_per_100g: float | None = Field(default=None, ge=0)
    carbs_per_100g: float | None = Field(default=None, ge=0)

    @field_validator("name")
    @classmethod
    def valid_name(cls, value: str | None) -> str | None:
        if value is not None:
            value = value.strip()
            if not value:
                raise ValueError("Название продукта не может быть пустым")
        return value


class CatalogVersionRead(BaseModel):
    version: int = Field(ge=1)


class ProductRead(ProductCreate):
    id: str
    created_at: datetime
    model_config = ConfigDict(from_attributes=True)


# Diary uses a fixed set of meal names shared with the current Ukrainian React UI.
from datetime import date as DateType
from pydantic import model_validator

MealName = Literal["Сніданок", "Обід", "Вечеря", "Перекус"]


class CustomDiaryProduct(ProductBase):
    """For a demo recipe; not added to the shared products catalog."""
    pass


class DiaryEntryCreate(BaseModel):
    product_id: str | None = None
    measurement_id: UUID | None = Field(default=None, description="ID запису архіву зважувань (поле id, не measurement_id пристрою)")
    custom_product: CustomDiaryProduct | None = None
    date: DateType
    meal: MealName
    grams: float = Field(gt=0, le=10000, allow_inf_nan=False)

    @model_validator(mode="after")
    def exactly_one_source(self):
        if (self.product_id is None) == (self.custom_product is None):
            raise ValueError("Оберіть продукт з каталогу або передайте custom_product")
        if self.measurement_id is not None and self.product_id is None:
            raise ValueError("Для зважування оберіть продукт з каталогу")
        return self


class DiaryEntryUpdate(BaseModel):
    product_id: str | None = None
    date: DateType | None = None
    meal: MealName | None = None
    grams: float | None = Field(default=None, gt=0, le=10000, allow_inf_nan=False)


class DiaryEntryRead(BaseModel):
    id: str
    version: int
    measurement_id: str | None = None
    measurement_source: Literal["esp32"] | None = None
    product_id: str | None
    name: str
    date: DateType
    meal: MealName
    grams: float
    calories: float
    protein: float
    fat: float
    carbs: float
    created_at: datetime
    model_config = ConfigDict(from_attributes=True)


class RecipeIngredientCreate(BaseModel):
    product_id: str = Field(min_length=1, max_length=36)
    grams: float = Field(gt=0, le=10000, allow_inf_nan=False)


class RecipeBase(BaseModel):
    name: str = Field(min_length=1, max_length=160)
    description: str = Field(default="", max_length=1000)
    prep_minutes: int = Field(default=15, ge=1, le=1440)
    servings: int = Field(default=1, ge=1, le=30)
    ingredients: list[RecipeIngredientCreate] = Field(min_length=1, max_length=20)

    @field_validator('name')
    @classmethod
    def recipe_name(cls, value: str) -> str:
        value = value.strip()
        if not value:
            raise ValueError('Назва рецепта не може бути порожньою')
        return value

    @model_validator(mode='after')
    def unique_ingredients(self):
        ids = [item.product_id for item in self.ingredients]
        if len(ids) != len(set(ids)):
            raise ValueError('Один продукт не можна додавати двічі; об’єднайте масу')
        return self


class RecipeCreate(RecipeBase):
    pass


class RecipeUpdate(BaseModel):
    name: str | None = Field(default=None, min_length=1, max_length=160)
    description: str | None = Field(default=None, max_length=1000)
    prep_minutes: int | None = Field(default=None, ge=1, le=1440)
    servings: int | None = Field(default=None, ge=1, le=30)
    ingredients: list[RecipeIngredientCreate] | None = Field(default=None, min_length=1, max_length=20)

    @field_validator('name')
    @classmethod
    def update_name(cls, value: str | None) -> str | None:
        if value is not None and not value.strip():
            raise ValueError('Назва рецепта не може бути порожньою')
        return value.strip() if value is not None else value

    @model_validator(mode='after')
    def unique_ingredients(self):
        if self.ingredients is not None:
            ids = [i.product_id for i in self.ingredients]
            if len(ids) != len(set(ids)):
                raise ValueError('Продукти в складі не повинні повторюватися')
        return self


class RecipeIngredientRead(BaseModel):
    product_id: str | None
    name: str
    grams: float
    model_config = ConfigDict(from_attributes=True)


class RecipeRead(BaseModel):
    id: str
    name: str
    description: str
    prep_minutes: int
    servings: int
    ingredients: list[RecipeIngredientRead]
    grams: float
    calories: float
    protein: float
    fat: float
    carbs: float
    created_at: datetime


class SettingsRead(BaseModel):
    calories: float
    protein: float
    carbs: float
    fat: float
    model_config = ConfigDict(from_attributes=True)


class SettingsUpdate(BaseModel):
    calories: float = Field(gt=0, le=20000, allow_inf_nan=False)
    protein: float = Field(ge=0, le=2000, allow_inf_nan=False)
    carbs: float = Field(ge=0, le=2000, allow_inf_nan=False)
    fat: float = Field(ge=0, le=2000, allow_inf_nan=False)


class LabelParseRequest(BaseModel):
    text: str = Field(min_length=1, max_length=20000)

    @field_validator("text")
    @classmethod
    def non_blank_text(cls, value: str) -> str:
        if not value.strip():
            raise ValueError("Текст етикетки не може бути порожнім")
        return value.strip()


class LabelProductDraft(BaseModel):
    """Unverified values transcribed from a label; never a saved product."""
    name: str | None = Field(default=None, max_length=160)
    brand: str | None = Field(default=None, max_length=160)
    barcode: Barcode | None = None
    calories_per_100g: float | None = Field(default=None, ge=0, allow_inf_nan=False)
    protein_per_100g: float | None = Field(default=None, ge=0, allow_inf_nan=False)
    fat_per_100g: float | None = Field(default=None, ge=0, allow_inf_nan=False)
    carbs_per_100g: float | None = Field(default=None, ge=0, allow_inf_nan=False)
    requires_review: Literal[True] = True


# Stateless culinary chat: the client sends the recent conversation.
class AdvisorChatMessage(BaseModel):
    model_config = ConfigDict(extra="forbid")
    role: Literal["user", "assistant"]
    content: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=3000)]


class AdvisorChatRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")
    messages: list[AdvisorChatMessage] = Field(min_length=1, max_length=13)

    @model_validator(mode="after")
    def valid_conversation(self):
        for index, message in enumerate(self.messages):
            expected = "user" if index % 2 == 0 else "assistant"
            if message.role != expected:
                raise ValueError("Повідомлення мають чергуватися: користувач, помічник")
        if self.messages[-1].role != "user":
            raise ValueError("Останнє повідомлення має бути від користувача")
        if sum(len(message.content) for message in self.messages) > 8000:
            raise ValueError("Історія розмови задовга")
        return self


class AdvisorChatRead(BaseModel):
    reply: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=3000)]
    source: Literal["gemini", "local"] = "gemini"
    model: str
