"""SQL tables. Nutrition values describe 100 grams of product."""
from datetime import date as DateType, datetime, timezone
from uuid import uuid4

from sqlalchemy import Date, DateTime, Float, String, Integer, ForeignKey, Index, UniqueConstraint, CheckConstraint, LargeBinary
from sqlalchemy.orm import Mapped, mapped_column, relationship

from app.db import Base
from app.product_categories import CATEGORY_CHECK, DEFAULT_PRODUCT_CATEGORY


class User(Base):
    __tablename__ = "users"

    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=lambda: str(uuid4()))
    email: Mapped[str] = mapped_column(String(254), unique=True, nullable=False, index=True)
    name: Mapped[str] = mapped_column(String(120), nullable=False)
    password_hash: Mapped[str] = mapped_column(String(255), nullable=False)
    # Revision of this account's product catalog; existing catalogs start at 1.
    catalog_version: Mapped[int] = mapped_column(Integer, nullable=False, default=1, server_default="1")
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), default=lambda: datetime.now(timezone.utc), nullable=False
    )


class UserAvatar(Base):
    """Private account photo; one normalized JPEG per user."""
    __tablename__ = "user_avatars"

    user_id: Mapped[str] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), primary_key=True)
    version: Mapped[str] = mapped_column(String(36), nullable=False)
    image: Mapped[bytes] = mapped_column(LargeBinary, nullable=False, deferred=True)


class Product(Base):
    __tablename__ = "products"

    __table_args__ = (
        Index("ux_products_user_barcode", "user_id", "barcode", unique=True),
    )

    user_id: Mapped[str | None] = mapped_column(ForeignKey("users.id"), nullable=True, index=True)
    barcode: Mapped[str | None] = mapped_column(String(14), nullable=True)
    category: Mapped[str] = mapped_column(
        String(20), CheckConstraint(CATEGORY_CHECK, name="ck_product_category"),
        nullable=False, default=DEFAULT_PRODUCT_CATEGORY, server_default=DEFAULT_PRODUCT_CATEGORY,
    )
    # Client-declared origin, not independent verification of the values.
    value_source: Mapped[str] = mapped_column(
        String(20), CheckConstraint("value_source IN ('unknown', 'manual', 'ocr_reviewed')", name="ck_product_value_source"),
        nullable=False, default="unknown", server_default="unknown",
    )

    id: Mapped[str] = mapped_column(
        String(36), primary_key=True, default=lambda: str(uuid4())
    )
    name: Mapped[str] = mapped_column(String(160), nullable=False, index=True)
    brand: Mapped[str | None] = mapped_column(String(160), nullable=True)
    calories_per_100g: Mapped[float] = mapped_column(Float, nullable=False)
    protein_per_100g: Mapped[float] = mapped_column(Float, nullable=False)
    fat_per_100g: Mapped[float] = mapped_column(Float, nullable=False)
    carbs_per_100g: Mapped[float] = mapped_column(Float, nullable=False)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), default=lambda: datetime.now(timezone.utc), nullable=False
    )


class DiaryEntry(Base):
    """A diary record keeps a nutritional snapshot even if its product is edited/deleted."""
    __tablename__ = "diary_entries"
    __table_args__ = (Index("ux_diary_measurement", "measurement_id", unique=True),)

    user_id: Mapped[str | None] = mapped_column(ForeignKey("users.id"), nullable=True, index=True)

    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=lambda: str(uuid4()))
    product_id: Mapped[str | None] = mapped_column(String(36), nullable=True, index=True)
    name: Mapped[str] = mapped_column(String(160), nullable=False)
    meal: Mapped[str] = mapped_column(String(20), nullable=False)
    date: Mapped[DateType] = mapped_column(Date, nullable=False, index=True)
    grams: Mapped[float] = mapped_column(Float, nullable=False)
    calories_per_100g: Mapped[float] = mapped_column(Float, nullable=False)
    protein_per_100g: Mapped[float] = mapped_column(Float, nullable=False)
    fat_per_100g: Mapped[float] = mapped_column(Float, nullable=False)
    carbs_per_100g: Mapped[float] = mapped_column(Float, nullable=False)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), default=lambda: datetime.now(timezone.utc), nullable=False
    )

    # Internal archive row ID, not the device event UUID. Null means manual input.
    measurement_id: Mapped[str | None] = mapped_column(ForeignKey("weight_measurements.id"), nullable=True)
    measurement_source: Mapped[str | None] = mapped_column(String(20), nullable=True)

    version: Mapped[int] = mapped_column(Integer, nullable=False, default=1, server_default="1")
    __mapper_args__ = {"version_id_col": version}

    @property
    def calories(self) -> float:
        return round(self.calories_per_100g * self.grams / 100)

    @property
    def protein(self) -> float:
        return round(self.protein_per_100g * self.grams / 100, 1)

    @property
    def fat(self) -> float:
        return round(self.fat_per_100g * self.grams / 100, 1)

    @property
    def carbs(self) -> float:
        return round(self.carbs_per_100g * self.grams / 100, 1)


class DiaryOperation(Base):
    """Durable idempotency receipt, without a copy of deleted diary contents."""
    __tablename__ = "diary_operations"

    user_id: Mapped[str] = mapped_column(ForeignKey("users.id"), primary_key=True)
    operation_id: Mapped[str] = mapped_column(String(36), primary_key=True)
    fingerprint: Mapped[str] = mapped_column(String(64), nullable=False)
    entry_id: Mapped[str | None] = mapped_column(String(36), nullable=True)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), default=lambda: datetime.now(timezone.utc), nullable=False
    )


class Recipe(Base):
    """User-created recipe. Components preserve nutrition snapshots of their products."""
    __tablename__ = "recipes"

    user_id: Mapped[str | None] = mapped_column(ForeignKey("users.id"), nullable=True, index=True)

    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=lambda: str(uuid4()))
    name: Mapped[str] = mapped_column(String(160), nullable=False)
    description: Mapped[str] = mapped_column(String(1000), nullable=False, default="")
    prep_minutes: Mapped[int] = mapped_column(Integer, nullable=False, default=15)
    servings: Mapped[int] = mapped_column(Integer, nullable=False, default=1)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), default=lambda: datetime.now(timezone.utc), nullable=False
    )
    ingredients: Mapped[list["RecipeIngredient"]] = relationship(
        back_populates="recipe", cascade="all, delete-orphan", lazy="selectin", order_by="RecipeIngredient.position"
    )


class RecipeIngredient(Base):
    __tablename__ = "recipe_ingredients"

    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=lambda: str(uuid4()))
    recipe_id: Mapped[str] = mapped_column(ForeignKey("recipes.id", ondelete="CASCADE"), nullable=False)
    position: Mapped[int] = mapped_column(Integer, nullable=False)
    product_id: Mapped[str | None] = mapped_column(String(36), nullable=True)
    name: Mapped[str] = mapped_column(String(160), nullable=False)
    grams: Mapped[float] = mapped_column(Float, nullable=False)
    calories_per_100g: Mapped[float] = mapped_column(Float, nullable=False)
    protein_per_100g: Mapped[float] = mapped_column(Float, nullable=False)
    fat_per_100g: Mapped[float] = mapped_column(Float, nullable=False)
    carbs_per_100g: Mapped[float] = mapped_column(Float, nullable=False)
    recipe: Mapped[Recipe] = relationship(back_populates="ingredients")


class AppSettings(Base):
    """Single local demo profile (this project has no user accounts yet)."""
    __tablename__ = "app_settings"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, default=1)
    calories: Mapped[float] = mapped_column(Float, nullable=False, default=2000)
    protein: Mapped[float] = mapped_column(Float, nullable=False, default=110)
    carbs: Mapped[float] = mapped_column(Float, nullable=False, default=240)
    fat: Mapped[float] = mapped_column(Float, nullable=False, default=67)


class UserSettings(Base):
    __tablename__ = "user_settings"

    user_id: Mapped[str] = mapped_column(ForeignKey("users.id"), primary_key=True)
    calories: Mapped[float] = mapped_column(Float, nullable=False, default=2000)
    protein: Mapped[float] = mapped_column(Float, nullable=False, default=110)
    carbs: Mapped[float] = mapped_column(Float, nullable=False, default=240)
    fat: Mapped[float] = mapped_column(Float, nullable=False, default=67)


class WeightMeasurement(Base):
    """Confirmed object-mass readings from a bench-test scale or ESP32."""
    __tablename__ = "weight_measurements"
    __table_args__ = (
        UniqueConstraint("user_id", "measurement_id", name="ux_measurement_user_event"),
        CheckConstraint("mass_grams > 0 AND mass_grams <= 100000", name="ck_measurement_mass"),
        CheckConstraint("source IN ('simulation', 'esp32')", name="ck_measurement_source"),
        CheckConstraint("unit = 'g'", name="ck_measurement_unit"),
    )

    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=lambda: str(uuid4()))
    user_id: Mapped[str] = mapped_column(ForeignKey("users.id"), nullable=False, index=True)
    measurement_id: Mapped[str] = mapped_column(String(36), nullable=False)
    device_id: Mapped[str] = mapped_column(String(80), nullable=False)
    mass_grams: Mapped[float] = mapped_column(Float, nullable=False)
    source: Mapped[str] = mapped_column(String(20), nullable=False)
    unit: Mapped[str] = mapped_column(String(1), nullable=False)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), default=lambda: datetime.now(timezone.utc), nullable=False
    )


class MeasurementTestLink(Base):
    """Simulation-only product association; deliberately not a DiaryEntry."""
    __tablename__ = "measurement_test_links"
    measurement_id: Mapped[str] = mapped_column(ForeignKey("weight_measurements.id"), primary_key=True)
    user_id: Mapped[str] = mapped_column(ForeignKey("users.id"), nullable=False, index=True)
    product_id: Mapped[str] = mapped_column(String(36), nullable=False)
    product_name: Mapped[str] = mapped_column(String(160), nullable=False)
    mass_grams: Mapped[float] = mapped_column(Float, nullable=False)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=lambda: datetime.now(timezone.utc), nullable=False)
