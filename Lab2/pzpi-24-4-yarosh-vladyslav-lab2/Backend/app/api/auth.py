"""Registration, login and current account."""
from datetime import datetime
from uuid import uuid4
from typing import Annotated, Literal

from fastapi import APIRouter, Depends, HTTPException, Response, File, UploadFile
from pydantic import BaseModel, ConfigDict, EmailStr, Field, field_validator
from sqlalchemy import select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.db import get_db
from app.models import User, UserSettings, UserAvatar
from app.avatar_image import normalize_avatar, MAX_AVATAR_BYTES
from app.security import CurrentUser, DUMMY_HASH, hash_password, issue_token, verify_password, unauthorized

router = APIRouter(prefix='/api/auth', tags=['Auth'])
DbSession = Annotated[Session, Depends(get_db)]


class LoginData(BaseModel):
    email: EmailStr
    password: str = Field(min_length=1, max_length=128)


class RegisterData(LoginData):
    password: str = Field(min_length=8, max_length=128)
    name: str = Field(min_length=1, max_length=120)

    @field_validator('name')
    @classmethod
    def clean_name(cls, value: str) -> str:
        if not value.strip():
            raise ValueError('Ім’я не може бути порожнім')
        return value.strip()


class UserRead(BaseModel):
    model_config = ConfigDict(from_attributes=True)
    id: str
    email: EmailStr
    name: str
    created_at: datetime
    avatar_url: str | None = None
    avatar_version: str | None = None


class TokenRead(BaseModel):
    access_token: str
    token_type: Literal['bearer'] = 'bearer'


@router.post('/register', response_model=UserRead, status_code=201)
def register(data: RegisterData, db: DbSession):
    user = User(email=data.email.lower(), name=data.name, password_hash=hash_password(data.password))
    db.add(user)
    try:
        db.flush()
        db.add(UserSettings(user_id=user.id))
        db.commit()
    except IntegrityError:
        db.rollback()
        raise HTTPException(409, 'Користувач з такою електронною поштою вже існує') from None
    db.refresh(user)
    return user


@router.post('/login', response_model=TokenRead)
def login(data: LoginData, db: DbSession, response: Response):
    user = db.scalar(select(User).where(User.email == data.email.lower()))
    valid = verify_password(data.password, user.password_hash if user else DUMMY_HASH)
    if not valid or user is None:
        raise unauthorized()
    response.headers['Cache-Control'] = 'no-store'
    return TokenRead(access_token=issue_token(user.id))


@router.get('/me', response_model=UserRead)
def me(user: CurrentUser, response: Response, db: DbSession):
    response.headers['Cache-Control'] = 'no-store'
    version = db.scalar(select(UserAvatar.version).where(UserAvatar.user_id == user.id))
    return _user_with_avatar(user, version)


def _user_with_avatar(user: User, version: str | None) -> UserRead:
    return UserRead.model_validate(user).model_copy(update={
        'avatar_url': '/api/auth/me/avatar' if version is not None else None,
        'avatar_version': version,
    })


@router.put('/me/avatar', response_model=UserRead)
def upload_avatar(user: CurrentUser, db: DbSession, response: Response,
                  file: Annotated[UploadFile, File(description='JPEG, PNG або WebP, до 5 МіБ')]):
    # Do not trust the filename, extension or client-supplied MIME type.
    data = file.file.read(MAX_AVATAR_BYTES + 1)
    image = normalize_avatar(data)
    version = str(uuid4())
    avatar = db.get(UserAvatar, user.id)
    if avatar is None:
        db.add(UserAvatar(user_id=user.id, version=version, image=image))
    else:
        avatar.version = version
        avatar.image = image
    try:
        db.commit()
    except IntegrityError:
        db.rollback()
        raise HTTPException(409, 'Аватар змінено одночасно. Повторіть запит.') from None
    response.headers['Cache-Control'] = 'no-store'
    return _user_with_avatar(user, version)


@router.get('/me/avatar', response_class=Response, responses={
    200: {'content': {'image/jpeg': {}}, 'description': 'Поточний аватар'},
    404: {'description': 'Аватар відсутній'},
})
def get_avatar(user: CurrentUser, db: DbSession):
    image = db.scalar(select(UserAvatar.image).where(UserAvatar.user_id == user.id))
    if image is None:
        raise HTTPException(404, 'Аватар відсутній', headers={'Cache-Control': 'no-store'})
    return Response(content=image, media_type='image/jpeg', headers={
        'Cache-Control': 'private, no-store',
        'X-Content-Type-Options': 'nosniff',
    })


@router.delete('/me/avatar', status_code=204, response_class=Response)
def delete_avatar(user: CurrentUser, db: DbSession):
    from sqlalchemy import delete
    db.execute(delete(UserAvatar).where(UserAvatar.user_id == user.id))
    db.commit()
    return Response(status_code=204, headers={'Cache-Control': 'no-store'})
