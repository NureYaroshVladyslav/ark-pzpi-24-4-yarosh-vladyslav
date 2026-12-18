import os
from contextlib import contextmanager
from uuid import uuid4

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import create_engine, text
from sqlalchemy.engine import make_url
from sqlalchemy.orm import Session
from sqlalchemy.pool import StaticPool
from sqlalchemy.schema import CreateSchema, DropSchema

from app.db import Base, get_db
from app.main import app
import app.main as main


TEST_URL_ENV = 'SMARTNUTRITION_TEST_DATABASE_URL'


def login_account(client, email='qa@example.com'):
    data = {'email': email, 'password': 'QA-test-password-123', 'name': 'QA'}
    assert client.post('/api/auth/register', json=data).status_code == 201
    response = client.post('/api/auth/login', json=data)
    assert response.status_code == 200, response.text
    return {'Authorization': 'Bearer ' + response.json()['access_token']}


@contextmanager
def _isolated_engine():
    test_url = os.environ.get(TEST_URL_ENV)
    if test_url is None:
        engine = create_engine(
            'sqlite://',
            connect_args={'check_same_thread': False},
            poolclass=StaticPool,
        )
        try:
            yield engine
        finally:
            engine.dispose()
        return

    url = make_url(test_url)
    if (
        url.drivername != 'postgresql+psycopg'
        or url.host != '127.0.0.1'
        or url.port != 5432
        or url.database != 'smartnutrition_test'
        or url.username != 'smartnutrition_test_user'
        or url.query
    ):
        raise RuntimeError('Refusing to use anything other than the dedicated local PostgreSQL test database.')

    # Each test gets a fresh schema, so commits made by API endpoints do not
    # leak into another test. Never drop tables in the public schema.
    schema = 'qa_' + uuid4().hex
    admin_engine = create_engine(url)
    engine = None
    schema_created = False
    try:
        with admin_engine.begin() as conn:
            identity = conn.execute(text('SELECT current_database(), current_user')).one()
            if tuple(identity) != ('smartnutrition_test', 'smartnutrition_test_user'):
                raise RuntimeError('Unexpected PostgreSQL database or user.')
            conn.execute(CreateSchema(schema))
        schema_created = True

        engine = create_engine(url, connect_args={'options': f'-csearch_path={schema}'})
        with engine.connect() as conn:
            if conn.execute(text('SELECT current_schema()')).scalar_one() != schema:
                raise RuntimeError('PostgreSQL test schema isolation failed.')
        yield engine
    finally:
        try:
            if engine is not None:
                engine.dispose()
            if schema_created:
                with admin_engine.begin() as conn:
                    conn.execute(DropSchema(schema, cascade=True))
        finally:
            admin_engine.dispose()


@pytest.fixture
def raw_client(monkeypatch):
    with _isolated_engine() as engine:
        monkeypatch.setattr(main, 'engine', engine)

        def override():
            with Session(engine) as db:
                yield db

        app.dependency_overrides[get_db] = override
        try:
            with TestClient(app) as test_client:
                yield test_client
        finally:
            app.dependency_overrides.clear()


@pytest.fixture
def client(raw_client):
    raw_client.headers.update(login_account(raw_client))
    yield raw_client
