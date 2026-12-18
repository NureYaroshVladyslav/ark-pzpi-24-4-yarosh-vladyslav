"""Catalog classification, filtering and migration with synthetic QA fixtures."""
import pytest
from sqlalchemy import text
from sqlalchemy.exc import IntegrityError
from app.migrations import migrate_legacy_schema
from app.product_categories import CATEGORY_LABELS
from tests.helpers import _isolated_engine, login_account

PATH = '/api/products'
DATA = dict(name='QA fixture', calories_per_100g=1, protein_per_100g=1,
            fat_per_100g=1, carbs_per_100g=1)


def add(client, **fields):
    result = client.post(PATH, json={**DATA, **fields})
    assert result.status_code == 201, result.text
    return result.json()


def test_categories_dictionary(client):
    result = client.get(f'{PATH}/categories')
    assert result.status_code == 200
    assert result.json() == [dict(code=k, label=v) for k, v in CATEGORY_LABELS.items()]
    assert len(result.json()) == 10


def test_categories_require_auth(raw_client):
    assert raw_client.get(f'{PATH}/categories').status_code == 401
    assert raw_client.get(PATH, params={'category': 'fruit'}).status_code == 401


def test_category_roundtrip(client):
    for code in CATEGORY_LABELS:
        row = add(client, category=code)
        assert row['category'] == code
        assert client.get(f'{PATH}/{row["id"]}').json()['category'] == code
    assert {p['category'] for p in client.get(PATH).json()} == set(CATEGORY_LABELS)


def test_legacy_default_and_barcode(client):
    row = add(client, barcode='12345678')
    assert row['category'] == 'other'
    assert client.get(f'{PATH}/barcode/12345678').json()['category'] == 'other'


@pytest.mark.parametrize('category', ['invalid', '', None, 'Фрукти'])
def test_invalid_category(client, category):
    assert client.post(PATH, json={**DATA, 'category': category}).status_code == 422
    row = add(client, category='fruit')
    path = f'{PATH}/{row["id"]}'
    assert client.patch(path, json={'category': category}).status_code == 422
    assert client.get(path).json()['category'] == 'fruit'


def test_category_change_preserves_provenance(client):
    row = add(client, category='fruit', value_source='ocr_reviewed')
    path = f'{PATH}/{row["id"]}'
    changed = client.patch(path, json={'category': 'dairy'})
    assert changed.status_code == 200
    assert changed.json()['category'] == 'dairy'
    assert changed.json()['value_source'] == 'ocr_reviewed'
    assert client.patch(path, json={'name': 'QA renamed'}).json()['category'] == 'dairy'
    assert client.patch(path, json={'protein_per_100g': 2}).json()['value_source'] == 'unknown'
    assert client.get(path).json()['category'] == 'dairy'


def test_combined_filters_and_unicode_search(client):
    a = add(client, name='QA ЯБЛУКО', category='fruit', value_source='manual', barcode='0123456789012')
    b = add(client, name='QA яблуко 2', category='fruit', value_source='ocr_reviewed')
    c = add(client, name='QA яблуко 3', category='other', value_source='manual')
    d = add(client, name='QA інше', category='fruit', value_source='unknown')
    def ids(params):
        res = client.get(PATH, params=params)
        assert res.status_code == 200, res.text
        return {x['id'] for x in res.json()}
    assert ids({}) == {a['id'], b['id'], c['id'], d['id']}
    assert ids({'q': '  ЯбЛуКо  '}) == {a['id'], b['id'], c['id']}
    assert ids({'q': '012345'}) == {a['id']}
    assert ids({'category': 'fruit'}) == {a['id'], b['id'], d['id']}
    assert ids({'value_source': 'manual'}) == {a['id'], c['id']}
    assert ids([('category', 'fruit'), ('value_source', 'manual'), ('value_source', 'ocr_reviewed'), ('q', 'яблуко')]) == {a['id'], b['id']}
    assert ids({'category': 'fish', 'q': 'яблуко'}) == set()
    assert ids({'q': '%'}) == set()
    assert ids({'q': '   '}) == {a['id'], b['id'], c['id'], d['id']}


@pytest.mark.parametrize('params', [{'category': 'bad'}, {'value_source': 'bad'}, {'q': 'x'*161}])
def test_invalid_filters(client, params):
    assert client.get(PATH, params=params).status_code == 422


def test_filtered_account_isolation(raw_client):
    a = login_account(raw_client, 'category-a@example.com')
    b = login_account(raw_client, 'category-b@example.com')
    payload = {**DATA, 'category': 'fruit', 'value_source': 'manual'}
    row = raw_client.post(PATH, headers=a, json=payload).json()
    params = {'category': 'fruit', 'value_source': 'manual', 'q': 'QA'}
    assert raw_client.get(PATH, headers=b, params=params).json() == []
    assert raw_client.get(PATH, headers=a, params=params).json()[0]['id'] == row['id']
    assert raw_client.patch(f'{PATH}/{row["id"]}', headers=b, json={'category': 'fish'}).status_code == 404


def test_category_migration_preserves_data_and_is_repeatable():
    with _isolated_engine() as engine:
        with engine.begin() as conn:
            conn.execute(text('CREATE TABLE products (id VARCHAR(36) PRIMARY KEY, user_id VARCHAR(36), barcode VARCHAR(14), name VARCHAR(160), value_source VARCHAR(20) NOT NULL)'))
            conn.execute(text('CREATE TABLE diary_entries (id VARCHAR(36) PRIMARY KEY, user_id VARCHAR(36), version INTEGER NOT NULL DEFAULT 1)'))
            conn.execute(text('CREATE TABLE recipes (id VARCHAR(36) PRIMARY KEY, user_id VARCHAR(36))'))
            conn.execute(text("INSERT INTO products VALUES ('old','owner','12345678','QA old','ocr_reviewed')"))
        migrate_legacy_schema(engine)
        with engine.begin() as conn:
            assert tuple(conn.execute(text('SELECT * FROM products')).one()) == ('old','owner','12345678','QA old','ocr_reviewed','other')
            conn.execute(text("UPDATE products SET category='fruit' WHERE id='old'"))
        migrate_legacy_schema(engine)
        with engine.connect() as conn:
            assert conn.execute(text('SELECT category FROM products')).scalar_one() == 'fruit'
        with pytest.raises(IntegrityError), engine.begin() as conn:
            conn.execute(text("UPDATE products SET category='invalid' WHERE id='old'"))
