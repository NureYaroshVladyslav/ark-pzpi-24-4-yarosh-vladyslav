"""Persist settings for the authenticated account."""
from typing import Annotated

from fastapi import APIRouter, Depends
from sqlalchemy.orm import Session

from app.db import get_db
from app.security import CurrentUser
from app.models import UserSettings
from app.schemas import SettingsRead, SettingsUpdate

router = APIRouter(prefix='/api/settings', tags=['Settings'])
DbSession = Annotated[Session, Depends(get_db)]


def _settings(db: Session, user: CurrentUser) -> UserSettings:
    row = db.get(UserSettings, user.id)
    if row is None:
        row = UserSettings(user_id=user.id, calories=2000, protein=110, carbs=240, fat=67)
        db.add(row)
        db.commit()
        db.refresh(row)
    return row


@router.get('', response_model=SettingsRead)
def get_settings(db: DbSession, user: CurrentUser):
    return _settings(db, user)


@router.put('', response_model=SettingsRead)
def save_settings(data: SettingsUpdate, db: DbSession, user: CurrentUser):
    row = _settings(db, user)
    for key, value in data.model_dump().items():
        setattr(row, key, value)
    db.commit()
    db.refresh(row)
    return row
