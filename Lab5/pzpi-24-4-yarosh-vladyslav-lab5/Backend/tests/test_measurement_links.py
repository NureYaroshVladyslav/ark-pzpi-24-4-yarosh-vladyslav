from uuid import uuid4
import hashlib
import json

import pytest
from sqlalchemy import create_engine, inspect, text
from sqlalchemy.orm import Session
from app.db import Base
from app.migrations import migrate_legacy_schema
from app.models import DiaryOperation, User, WeightMeasurement
from tests.helpers import login_account, _isolated_engine
from tests.test_diary import product_payload, _custom_entry
from tests.test_measurements import sample

M = '/api/measurements'
D = '/api/diary/entries'

def product(c, headers=None):
    r = c.post('/api/products', headers=headers, json=product_payload('QA fixture'))
    assert r.status_code == 201, r.text
    return r.json()['id']

def reading(c, source='simulation', grams=250, headers=None):
    r = c.post(M, headers=headers, json={**sample(), 'source': source, 'mass_grams': grams})
    assert r.status_code == 201, r.text
    return r.json()

def entry(p, m, grams=250):
    return {'product_id': p, 'measurement_id': m, 'date': '2026-12-11', 'meal': 'Обід', 'grams': grams}

def test_simulation_link_is_separate_and_idempotent(client):
    p = product(client)
    m = reading(client)
    path = f'{M}/{m["id"]}/test-link'
    first = client.post(path, json={'product_id':p})
    assert first.status_code == 201, first.text
    assert first.json()['source'] == 'simulation'
    assert first.json()['mass_grams'] == 250
    assert first.json()['measurement_id'] == m['id']
    assert first.json()['product_id'] == p
    replay = client.post(path, json={'product_id':p})
    assert replay.status_code == 200 and replay.json() == first.json()
    assert client.get(path).json() == first.json()
    assert client.post(path, json={'product_id':str(uuid4())}).status_code == 409
    assert client.get(D).json() == []
    assert client.get('/api/export?format=json').json()['entries'] == []
    assert client.post(D, json=entry(p,m['id'])).status_code == 422
    assert client.get(D).json() == []

def test_declared_esp32_link_fixture(client):
    p = product(client)
    m = reading(client, 'esp32')  # Synthetic protocol fixture, not a physical reading.
    data = entry(p, m['id'])
    key = {'Idempotency-Key':str(uuid4())}
    assert client.post(f'{M}/{m["id"]}/test-link', json={'product_id':p}).status_code == 422
    r = client.post(D,json=data,headers=key)
    assert r.status_code == 201, r.text
    row = r.json()
    assert row['measurement_id'] == m['id'] and row['measurement_source'] == 'esp32'
    assert row['grams'] == 250
    assert client.post(D,json=data,headers=key).json() == row
    assert client.post(D,json=data).status_code == 409
    path = f'{D}/{row["id"]}'
    assert client.get(path).json() == row
    assert client.get('/api/export?format=json').json()['entries'][0]['measurement_id'] == m['id']
    changed = client.patch(path,json={'meal':'Перекус'}).json()
    assert changed['measurement_id'] == m['id']
    changed = client.patch(path,json={'grams':251}).json()
    assert changed['measurement_id'] is None and changed['measurement_source'] is None
    assert client.get(M+'/'+m['id']).json()['mass_grams'] == 250

def test_reject_wrong_mass_event_id_and_unknown_measurement(client):
    p = product(client)
    m = reading(client,'esp32')
    assert client.post(D,json=entry(p,m['id'],251)).status_code == 422
    assert client.post(D,json=entry(p,m['measurement_id'])).status_code == 404
    assert client.post(D,json=entry(p,str(uuid4()))).status_code == 404
    assert client.post(D,json={**_custom_entry(),'measurement_id':m['id']}).status_code == 422
    assert client.get(D).json() == []

def test_account_isolation(raw_client):
    a=login_account(raw_client,'link-a@example.com'); b=login_account(raw_client,'link-b@example.com')
    pa=product(raw_client,a); pb=product(raw_client,b)
    m=reading(raw_client,headers=a); physical=reading(raw_client,'esp32',headers=a)
    path=f'{M}/{m["id"]}/test-link'
    assert raw_client.post(path,headers=a,json={'product_id':pb}).status_code == 404
    assert raw_client.post(path,headers=b,json={'product_id':pb}).status_code == 404
    assert raw_client.post(path,headers=a,json={'product_id':pa}).status_code == 201
    assert raw_client.get(path,headers=b).status_code == 404
    assert raw_client.post(D,headers=b,json=entry(pb,physical['id'])).status_code == 404
    assert raw_client.post(D,headers=a,json=entry(pb,physical['id'])).status_code == 404
    assert raw_client.get(D,headers=b).json() == []

def test_manual_compatibility_and_old_idempotency_fingerprint(client):
    import app.main as main
    data = _custom_entry()
    key = str(uuid4())
    r = client.post(D,json=data,headers={'Idempotency-Key':key})
    assert r.status_code == 201, r.text
    assert r.json()['measurement_id'] is None and r.json()['measurement_source'] is None
    from app.schemas import DiaryEntryCreate
    old_payload = DiaryEntryCreate.model_validate(data).model_dump(mode='json',exclude={'measurement_id'})
    old_hash = hashlib.sha256(json.dumps(['POST',None,old_payload],sort_keys=True,separators=(',',':'),allow_nan=False).encode()).hexdigest()
    with Session(main.engine) as db:
        user = db.query(User).one()
        assert db.get(DiaryOperation,(user.id,key)).fingerprint == old_hash
    assert client.post(D,json=data,headers={'Idempotency-Key':key}).json() == r.json()

def test_migration_preserves_existing_rows(tmp_path):
    engine = create_engine(f'sqlite:///{tmp_path / "legacy.db"}')
    try:
        Base.metadata.create_all(engine)
        with engine.begin() as conn:
            conn.exec_driver_sql('DROP TABLE diary_entries')
            conn.exec_driver_sql("""CREATE TABLE diary_entries (
                id VARCHAR(36) PRIMARY KEY, user_id VARCHAR(36) REFERENCES users(id),
                product_id VARCHAR(36), name VARCHAR(160) NOT NULL, meal VARCHAR(20) NOT NULL,
                date DATE NOT NULL, grams FLOAT NOT NULL, calories_per_100g FLOAT NOT NULL,
                protein_per_100g FLOAT NOT NULL, fat_per_100g FLOAT NOT NULL,
                carbs_per_100g FLOAT NOT NULL, created_at DATETIME NOT NULL,
                version INTEGER NOT NULL DEFAULT 1)""")
            conn.exec_driver_sql("INSERT INTO diary_entries (id,name,meal,date,grams,calories_per_100g,protein_per_100g,fat_per_100g,carbs_per_100g,created_at) VALUES ('legacy','QA','Обід','2026-12-11',100,100,5,4,11,'2026-12-11 00:00:00')")
        Base.metadata.create_all(engine)  # same startup order as the actual app
        migrate_legacy_schema(engine); migrate_legacy_schema(engine)
        with engine.connect() as conn:
            assert conn.execute(text('SELECT id, grams, measurement_id, measurement_source FROM diary_entries')).one() == ('legacy',100,None,None)
            assert any(i['name']=='ux_diary_measurement' and i['unique'] for i in inspect(conn).get_indexes('diary_entries'))
    finally:
        engine.dispose()


def test_legacy_migration_defers_link_until_target_exists():
    with _isolated_engine() as engine:
        with engine.begin() as conn:
            conn.execute(text('CREATE TABLE products (id VARCHAR(36) PRIMARY KEY, user_id VARCHAR(36), barcode VARCHAR(14), name VARCHAR(160))'))
            conn.execute(text('CREATE TABLE diary_entries (id VARCHAR(36) PRIMARY KEY, user_id VARCHAR(36))'))
            conn.execute(text('CREATE TABLE recipes (id VARCHAR(36) PRIMARY KEY, user_id VARCHAR(36))'))
            conn.execute(text("INSERT INTO diary_entries (id, user_id) VALUES ('legacy', NULL)"))
        migrate_legacy_schema(engine)
        migrate_legacy_schema(engine)
        with engine.connect() as conn:
            columns = {c['name'] for c in inspect(conn).get_columns('diary_entries')}
            assert 'version' in columns
            assert 'measurement_id' not in columns
            assert 'measurement_source' not in columns
            assert conn.execute(text('SELECT id, version FROM diary_entries')).one() == ('legacy', 1)
            assert {'value_source', 'category'} <= {c['name'] for c in inspect(conn).get_columns('products')}
        User.__table__.create(engine)
        WeightMeasurement.__table__.create(engine)
        migrate_legacy_schema(engine)
        migrate_legacy_schema(engine)
        with engine.connect() as conn:
            assert conn.execute(text('SELECT id, version, measurement_id, measurement_source FROM diary_entries')).one() == ('legacy', 1, None, None)
            assert any(fk['constrained_columns'] == ['measurement_id'] and fk['referred_table'] == 'weight_measurements' for fk in inspect(conn).get_foreign_keys('diary_entries'))
            assert any(i['name'] == 'ux_diary_measurement' and i['unique'] for i in inspect(conn).get_indexes('diary_entries'))
