"""Catalog revision API, account isolation and non-destructive migration."""
from sqlalchemy import inspect, text

from app.db import Base
from app.migrations import migrate_legacy_schema
from tests.helpers import _isolated_engine, login_account
from tests.test_products import sample_product


def revision(client, headers=None):
    response = client.get('/api/products/version', headers=headers)
    assert response.status_code == 200, response.text
    assert response.headers['cache-control'] == 'no-store'
    return response.json()['version']


def test_revision_tracks_actual_crud(client):
    assert revision(client) == 1
    assert client.get('/api/products').json() == []
    assert client.get('/api/products/categories').status_code == 200
    assert revision(client) == 1
    created = client.post('/api/products', json=sample_product())
    assert created.status_code == 201
    path = '/api/products/' + created.json()['id']
    assert revision(client) == 2
    assert client.get(path).status_code == 200
    assert client.patch(path, json={}).status_code == 200
    assert client.patch(path, json={'name': created.json()['name']}).status_code == 200
    assert revision(client) == 2
    assert client.patch(path, json={'name': 'QA updated', 'brand': 'QA'}).status_code == 200
    assert revision(client) == 3
    assert client.patch(path, json={'category': 'other'}).status_code == 200
    assert revision(client) == 3
    assert client.delete(path).status_code == 204
    assert revision(client) == 4
    assert client.get('/api/products').json() == []
    assert client.delete(path).status_code == 404
    assert revision(client) == 4


def test_failed_writes_do_not_advance_revision(client):
    product = dict(sample_product(), barcode='4820000000012')
    first = client.post('/api/products', json=product)
    assert first.status_code == 201
    second = client.post('/api/products', json=sample_product())
    assert second.status_code == 201
    path = '/api/products/' + second.json()['id']
    before = revision(client)
    assert client.post('/api/products', json=product).status_code == 409
    assert client.patch(path, json={'barcode': product['barcode']}).status_code == 409
    assert client.patch(path, json={'name': None}).status_code == 422
    assert client.post('/api/products', json={'name': 'QA'}).status_code == 422
    assert revision(client) == before
    assert client.get(path).json()['barcode'] is None


def test_revision_is_private(raw_client):
    assert raw_client.get('/api/products/version').status_code == 401
    a = login_account(raw_client, 'catalog-a@example.com')
    b = login_account(raw_client, 'catalog-b@example.com')
    assert revision(raw_client, a) == revision(raw_client, b) == 1
    created = raw_client.post('/api/products', json=sample_product(), headers=a)
    assert created.status_code == 201
    path = '/api/products/' + created.json()['id']
    assert revision(raw_client, a) == 2
    assert revision(raw_client, b) == 1
    assert raw_client.patch(path, json={'name':'QA other'}, headers=b).status_code == 404
    assert raw_client.delete(path, headers=b).status_code == 404
    assert revision(raw_client, a) == 2
    assert revision(raw_client, b) == 1
    assert raw_client.post('/api/products', json=sample_product(), headers=b).status_code == 201
    assert revision(raw_client, a) == revision(raw_client, b) == 2


def test_legacy_user_revision_migration_is_non_destructive():
    with _isolated_engine() as engine:
        Base.metadata.create_all(engine)
        with engine.begin() as conn:
            conn.execute(text('ALTER TABLE users DROP COLUMN catalog_version'))
            conn.execute(text("INSERT INTO users (id,email,name,password_hash,created_at) VALUES ('legacy','legacy@example.com','Legacy','test-hash','2026-12-12 00:00:00')"))
            conn.execute(text("INSERT INTO products (id,user_id,name,calories_per_100g,protein_per_100g,fat_per_100g,carbs_per_100g,created_at) VALUES ('product','legacy','QA',1,1,1,1,'2026-12-12 00:00:00')"))
        migrate_legacy_schema(engine)
        with engine.begin() as conn:
            assert 'catalog_version' in {c['name'] for c in inspect(conn).get_columns('users')}
            assert conn.execute(text('SELECT id, name, catalog_version FROM users')).one() == ('legacy','Legacy',1)
            assert conn.execute(text('SELECT id, user_id, name FROM products')).one() == ('product','legacy','QA')
            conn.execute(text('UPDATE users SET catalog_version=7'))
        migrate_legacy_schema(engine)
        with engine.connect() as conn:
            assert conn.execute(text('SELECT catalog_version FROM users')).scalar_one() == 7
