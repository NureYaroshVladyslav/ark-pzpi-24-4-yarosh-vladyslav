"""Authenticated archive of confirmed object-mass sensor measurements."""
from datetime import datetime, timezone
from typing import Annotated, Literal
from uuid import UUID

from fastapi import APIRouter, Depends, HTTPException, Query, Response
from pydantic import BaseModel, ConfigDict, Field, StringConstraints, field_validator
from sqlalchemy import select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.db import get_db
from app.models import WeightMeasurement, MeasurementTestLink, Product
from app.security import CurrentUser

router = APIRouter(prefix="/api/measurements", tags=["Measurements"])
DbSession = Annotated[Session, Depends(get_db)]
DeviceId = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=80)]


class MeasurementCreate(BaseModel):
    model_config = ConfigDict(extra="forbid")
    measurement_id: UUID
    device_id: DeviceId
    mass_grams: float = Field(gt=0, le=100000, allow_inf_nan=False, strict=True)
    unit: Literal["g"] = "g"
    source: Literal["simulation", "esp32"]


class MeasurementRead(MeasurementCreate):
    model_config = ConfigDict(from_attributes=True)
    id: str
    created_at: datetime

    @field_validator("created_at")
    @classmethod
    def utc_timestamp(cls, value: datetime) -> datetime:
        # SQLite does not preserve the timezone component.
        return value.replace(tzinfo=timezone.utc) if value.tzinfo is None else value.astimezone(timezone.utc)


def _existing(db: Session, user_id: str, event_id: str):
    return db.scalar(select(WeightMeasurement).where(
        WeightMeasurement.user_id == user_id,
        WeightMeasurement.measurement_id == event_id,
    ))


def _replay(existing: WeightMeasurement, data: MeasurementCreate, response: Response):
    if (existing.device_id, existing.mass_grams, existing.unit, existing.source) != (
        data.device_id, data.mass_grams, data.unit, data.source
    ):
        raise HTTPException(409, "Ідентифікатор вимірювання вже використано з іншими даними")
    response.status_code = 200
    return existing


@router.post("", response_model=MeasurementRead, status_code=201)
def save_measurement(data: MeasurementCreate, response: Response, db: DbSession, user: CurrentUser):
    event_id = str(data.measurement_id)
    existing = _existing(db, user.id, event_id)
    if existing is not None:
        return _replay(existing, data, response)
    row = WeightMeasurement(user_id=user.id, **data.model_dump(exclude={"measurement_id"}), measurement_id=event_id)
    db.add(row)
    try:
        db.commit()
    except IntegrityError:
        db.rollback()
        existing = _existing(db, user.id, event_id)
        if existing is not None:
            return _replay(existing, data, response)
        raise
    db.refresh(row)
    return row


class TestMeasurementCreate(MeasurementCreate):
    source: Literal["simulation"]


class MeasurementBatchCreate(BaseModel):
    model_config = ConfigDict(extra="forbid")
    measurements: list[TestMeasurementCreate] = Field(min_length=1, max_length=100)


class MeasurementBatchItem(BaseModel):
    measurement_id: UUID
    status: Literal["created", "replayed", "conflict"]
    measurement: MeasurementRead | None = None
    error: str | None = None


class MeasurementBatchRead(BaseModel):
    created: int
    replayed: int
    conflicts: int
    results: list[MeasurementBatchItem]


@router.post("/batch", response_model=MeasurementBatchRead)
def save_measurement_batch(data: MeasurementBatchCreate, db: DbSession, user: CurrentUser):
    """Import 1–100 test readings. Retry with unchanged event IDs after a lost response.

    Validate the entire request before writes; commit each item independently.
    Conflicts do not undo other items. Unexpected database errors abort the
    request; replay the original batch with unchanged IDs to recover.
    """
    results: list[MeasurementBatchItem] = []
    for item in data.measurements:
        item_response = Response(status_code=201)
        try:
            row = save_measurement(item, item_response, db, user)
        except HTTPException as exc:
            if exc.status_code != 409:
                raise
            results.append(MeasurementBatchItem(
                measurement_id=item.measurement_id, status="conflict", error=str(exc.detail),
            ))
        else:
            results.append(MeasurementBatchItem(
                measurement_id=item.measurement_id,
                status="created" if item_response.status_code == 201 else "replayed",
                measurement=MeasurementRead.model_validate(row),
            ))
    return MeasurementBatchRead(
        created=sum(item.status == "created" for item in results),
        replayed=sum(item.status == "replayed" for item in results),
        conflicts=sum(item.status == "conflict" for item in results),
        results=results,
    )


@router.get("", response_model=list[MeasurementRead])
def list_measurements(db: DbSession, user: CurrentUser,
                      limit: Annotated[int, Query(ge=1, le=200)] = 100,
                      offset: Annotated[int, Query(ge=0)] = 0):
    return db.scalars(select(WeightMeasurement).where(WeightMeasurement.user_id == user.id)
                      .order_by(WeightMeasurement.created_at.desc(), WeightMeasurement.id.desc())
                      .offset(offset).limit(limit)).all()


@router.get("/{measurement_id}", response_model=MeasurementRead)
def get_measurement(measurement_id: UUID, db: DbSession, user: CurrentUser):
    row = db.scalar(select(WeightMeasurement).where(
        WeightMeasurement.user_id == user.id,
        WeightMeasurement.id == str(measurement_id),
    ))
    if row is None:
        raise HTTPException(404, "Вимірювання не знайдено")
    return row


class TestLinkCreate(BaseModel):
    model_config = ConfigDict(extra="forbid")
    product_id: UUID


class TestLinkRead(BaseModel):
    model_config = ConfigDict(from_attributes=True)
    measurement_id: str
    product_id: str
    product_name: str
    mass_grams: float
    source: Literal["simulation"] = "simulation"
    created_at: datetime


@router.post("/{measurement_id}/test-link", status_code=201, response_model=TestLinkRead)
def create_test_link(measurement_id: UUID, data: TestLinkCreate, response: Response,
                     db: DbSession, user: CurrentUser):
    """Persist a simulation association separately from the real diary."""
    measurement = get_measurement(measurement_id, db, user)
    if measurement.source != "simulation":
        raise HTTPException(422, "Тестовий зв’язок доступний лише для симуляції")
    if measurement.mass_grams > 10000:
        raise HTTPException(422, "Маса перевищує допустиму межу запису")
    product_id = str(data.product_id)

    def replay(existing):
        if existing.product_id != product_id:
            raise HTTPException(409, "Зважування вже пов’язане з іншим тестовим продуктом")
        response.status_code = 200
        return existing

    existing = db.get(MeasurementTestLink, measurement.id)
    if existing is not None and existing.user_id == user.id:
        return replay(existing)
    product = db.scalar(select(Product).where(Product.id == product_id, Product.user_id == user.id))
    if product is None:
        raise HTTPException(404, "Продукт не знайдено в каталозі")
    key = measurement.id
    row = MeasurementTestLink(measurement_id=key, user_id=user.id, product_id=product.id,
                              product_name=product.name, mass_grams=measurement.mass_grams)
    db.add(row)
    try:
        db.commit()
    except IntegrityError:
        db.rollback()
        existing = db.get(MeasurementTestLink, key)
        if existing is not None and existing.user_id == user.id:
            return replay(existing)
        raise
    db.refresh(row)
    return row


@router.get("/{measurement_id}/test-link", response_model=TestLinkRead)
def get_test_link(measurement_id: UUID, db: DbSession, user: CurrentUser):
    row = db.scalar(select(MeasurementTestLink).where(
        MeasurementTestLink.measurement_id == str(measurement_id), MeasurementTestLink.user_id == user.id,
    ))
    if row is None:
        raise HTTPException(404, "Тестовий зв’язок не знайдено")
    return row
