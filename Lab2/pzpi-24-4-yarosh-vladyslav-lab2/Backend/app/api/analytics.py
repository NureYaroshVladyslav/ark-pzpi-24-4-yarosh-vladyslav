"""Read-only summaries of the saved diary snapshots for Overview and History.

These endpoints aggregate only the authenticated account’s diary entries.
"""
from datetime import date, timedelta
from typing import Annotated

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.db import get_db
from app.security import CurrentUser
from app.models import DiaryEntry

router = APIRouter(prefix="/api/analytics", tags=["Analytics"])
DbSession = Annotated[Session, Depends(get_db)]


class NutrientTotals(BaseModel):
    calories: int = 0
    protein: float = 0
    fat: float = 0
    carbs: float = 0


class DailySummary(BaseModel):
    date: date
    entry_count: int
    meal_count: int
    totals: NutrientTotals


class HistorySummary(BaseModel):
    start_date: date
    end_date: date
    entry_count: int
    active_days: int
    totals: NutrientTotals
    days: list[DailySummary]


def _total(rows: list[DiaryEntry]) -> NutrientTotals:
    # Use the same per-entry rounding as GET /api/diary/entries, so the UI
    # and aggregate endpoints show matching values for the same records.
    return NutrientTotals(
        calories=sum(row.calories for row in rows),
        protein=round(sum(row.protein for row in rows), 1),
        fat=round(sum(row.fat for row in rows), 1),
        carbs=round(sum(row.carbs for row in rows), 1),
    )


def _day(day: date, rows: list[DiaryEntry]) -> DailySummary:
    return DailySummary(
        date=day,
        entry_count=len(rows),
        meal_count=len({row.meal for row in rows}),
        totals=_total(rows),
    )


@router.get("/daily", response_model=DailySummary)
def daily_summary(date: date, db: DbSession, user: CurrentUser):
    rows = list(db.scalars(select(DiaryEntry).where(DiaryEntry.user_id == user.id).where(DiaryEntry.date == date)).all())
    return _day(date, rows)


@router.get("/history", response_model=HistorySummary)
def history_summary(start_date: date, end_date: date, db: DbSession, user: CurrentUser):
    span = (end_date - start_date).days
    if span < 0:
        raise HTTPException(status_code=422, detail="Дата початку має бути не пізніше дати кінця")
    if span > 365:
        raise HTTPException(status_code=422, detail="Максимальний період — 366 календарних днів")

    rows = list(db.scalars(select(DiaryEntry).where(DiaryEntry.user_id == user.id).where(
        DiaryEntry.date >= start_date, DiaryEntry.date <= end_date,
    )).all())
    grouped: dict[date, list[DiaryEntry]] = {}
    for row in rows:
        grouped.setdefault(row.date, []).append(row)
    days = [_day(start_date + timedelta(days=offset), grouped.get(start_date + timedelta(days=offset), []))
            for offset in range(span + 1)]
    return HistorySummary(
        start_date=start_date,
        end_date=end_date,
        entry_count=len(rows),
        active_days=sum(item.entry_count > 0 for item in days),
        totals=_total(rows),
        days=days,
    )
