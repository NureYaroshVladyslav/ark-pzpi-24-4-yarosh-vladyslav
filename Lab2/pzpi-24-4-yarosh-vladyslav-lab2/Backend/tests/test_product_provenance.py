"""Catalog metadata only; synthetic QA fixtures, not personal nutrition records."""
import pytest
from sqlalchemy import text
from sqlalchemy.exc import IntegrityError
from tests.helpers import _isolated_engine, login_account
from app.migrations import migrate_legacy_schema

PATH = '/api/products'
DATA = {'name': 'QA fixture', 'calories_per_100g': 1, 'protein_per_100g': 1,
        'fat_per_100g': 1, 'carbs_per_100g': 1}

@pytest.mark.parametrize('source', ['manual', 'ocr_reviewed', 'unknown'])
def test_source_roundtrip(client, source):
    result = client.post(PATH, json={**DATA, 'value_source': source, 'barcode': '12345678'})
    assert result.status_code == 201, result.text
    row = result.json()
    assert row['value_source'] == source
    assert client.get(f'{PATH}/{row["id"]}').json()['value_source'] == source
    assert client.get(PATH).json()[0]['value_source'] == source
    assert client.get(f'{PATH}/barcode/12345678').json()['value_source'] == source


def test_legacy_client_default(client):
    result = client.post(PATH, json=DATA)
    assert result.status_code == 201
    assert result.json()['value_source'] == 'unknown'


@pytest.mark.parametrize('source', ['esp32', 'verified', '', None])
def test_invalid_source(client, source):
    assert client.post(PATH, json={**DATA, 'value_source': source}).status_code == 422
    row = client.post(PATH, json={**DATA, 'value_source': 'manual'}).json()
    path = f'{PATH}/{row["id"]}'
    assert client.patch(path, json={'value_source': source}).status_code == 422
    assert client.get(path).json()['value_source'] == 'manual'


def test_legacy_edits_reset_stale_origin(client):
    row = client.post(PATH, json={**DATA, 'value_source': 'ocr_reviewed'}).json()
    path = f'{PATH}/{row["id"]}'
    assert client.patch(path, json={'name': 'QA renamed'}).json()['value_source'] == 'ocr_reviewed'
    assert client.patch(path, json={'protein_per_100g': 1}).json()['value_source'] == 'ocr_reviewed'
    assert client.patch(path, json={'protein_per_100g': 2}).json()['value_source'] == 'unknown'
    assert client.patch(path, json={'protein_per_100g': 3, 'value_source': 'manual'}).json()['value_source'] == 'manual'


def test_source_isolation(raw_client):
    a = login_account(raw_client, 'provenance-a@example.com')
    b = login_account(raw_client, 'provenance-b@example.com')
    row = raw_client.post(PATH, headers=a, json={**DATA, 'value_source': 'manual'}).json()
    path = f'{PATH}/{row["id"]}'
    assert raw_client.get(path, headers=b).status_code == 404
    assert raw_client.patch(path, headers=b, json={'value_source': 'ocr_reviewed'}).status_code == 404
    assert raw_client.get(path, headers=a).json()['value_source'] == 'manual'


def test_migration_preserves_legacy_and_is_repeatable():
    # Minimal pre-provenance schema in the same isolated backend used by API tests.
    with _isolated_engine() as engine:
        with engine.begin() as conn:
            conn.execute(text('CREATE TABLE products (id VARCHAR(36) PRIMARY KEY, user_id VARCHAR(36), barcode VARCHAR(14), name VARCHAR(160))'))
            conn.execute(text('CREATE TABLE diary_entries (id VARCHAR(36) PRIMARY KEY, user_id VARCHAR(36), version INTEGER NOT NULL DEFAULT 1)'))
            conn.execute(text('CREATE TABLE recipes (id VARCHAR(36) PRIMARY KEY, user_id VARCHAR(36))'))
            conn.execute(text("INSERT INTO products (id,user_id,barcode,name) VALUES ('old','owner','12345678','QA old')"))
        migrate_legacy_schema(engine)
        with engine.begin() as conn:
            assert conn.execute(text('SELECT id,user_id,barcode,name,value_source FROM products')).one() == ('old','owner','12345678','QA old','unknown')
            conn.execute(text("UPDATE products SET value_source='manual' WHERE id='old'"))
        migrate_legacy_schema(engine)
        with engine.connect() as conn:
            assert conn.execute(text('SELECT value_source FROM products')).scalar_one() == 'manual'
        with pytest.raises(IntegrityError), engine.begin() as conn:
            conn.execute(text("UPDATE products SET value_source='invalid' WHERE id='old'"))
