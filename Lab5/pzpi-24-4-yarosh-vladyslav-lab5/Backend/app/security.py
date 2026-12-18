"""Password hashing and short-lived signed access tokens."""
import os
import secrets
from datetime import datetime, timedelta, timezone
from typing import Annotated

import jwt
from argon2 import PasswordHasher
from argon2.exceptions import InvalidHashError, VerificationError
from fastapi import Depends, HTTPException
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from sqlalchemy.orm import Session

from app.db import get_db
from app.models import User

# Local-development fallback: ephemeral key; tokens expire on server restart.
# Set a persistent strong environment secret before using multiple workers.
SECRET = os.environ.get('SMARTNUTRITION_JWT_SECRET') or secrets.token_urlsafe(48)
if len(SECRET.encode()) < 32:
    raise RuntimeError('SMARTNUTRITION_JWT_SECRET must be at least 32 bytes')
ISSUER = 'smartnutrition'
AUDIENCE = 'smartnutrition-api'
TOKEN_MINUTES = 60
hasher = PasswordHasher()
DUMMY_HASH = hasher.hash(secrets.token_urlsafe(32))
bearer = HTTPBearer(auto_error=False)


def hash_password(password: str) -> str:
    return hasher.hash(password)


def verify_password(password: str, stored: str) -> bool:
    try:
        return hasher.verify(stored, password)
    except (VerificationError, InvalidHashError):
        return False


def unauthorized() -> HTTPException:
    return HTTPException(401, 'Необхідна авторизація або недійсний токен', headers={'WWW-Authenticate': 'Bearer'})


def issue_token(user_id: str) -> str:
    now = datetime.now(timezone.utc)
    return jwt.encode({'sub': user_id, 'iat': now, 'exp': now + timedelta(minutes=TOKEN_MINUTES),
                       'iss': ISSUER, 'aud': AUDIENCE}, SECRET, algorithm='HS256')


def get_current_user(credentials: Annotated[HTTPAuthorizationCredentials | None, Depends(bearer)],
                     db: Annotated[Session, Depends(get_db)]) -> User:
    if credentials is None:
        raise unauthorized()
    try:
        payload = jwt.decode(credentials.credentials, SECRET, algorithms=['HS256'],
                             issuer=ISSUER, audience=AUDIENCE,
                             options={'require': ['sub', 'iat', 'exp', 'iss', 'aud']})
        user = db.get(User, payload['sub'])
    except jwt.InvalidTokenError:
        raise unauthorized() from None
    if user is None:
        raise unauthorized()
    return user


CurrentUser = Annotated[User, Depends(get_current_user)]
