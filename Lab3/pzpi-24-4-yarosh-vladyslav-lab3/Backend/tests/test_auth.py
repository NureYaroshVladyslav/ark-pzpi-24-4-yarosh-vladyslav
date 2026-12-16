import jwt
from datetime import datetime, timedelta, timezone
from sqlalchemy import select
from app.db import get_db
from app.main import app
from app.models import User
from app.security import SECRET, ISSUER, AUDIENCE
from tests.helpers import login_account
from tests.test_products import sample_product


def test_registration_login_and_password_hash(raw_client):
    data = {'email': 'QA@example.com', 'name': ' QA ', 'password': 'QA-test-password-123'}
    r = raw_client.post('/api/auth/register', json=data)
    assert r.status_code == 201
    assert r.json()['email'] == 'qa@example.com' and r.json()['name'] == 'QA'
    assert 'password' not in r.json() and 'password_hash' not in r.json()
    with next_session() as db:
        stored = db.scalar(select(User))
        assert stored.password_hash.startswith('$argon2id$') and data['password'] not in stored.password_hash
    assert raw_client.post('/api/auth/register', json=data).status_code == 409
    assert raw_client.post('/api/auth/register', json={**data, 'email': 'bad'}).status_code == 422
    assert raw_client.post('/api/auth/register', json={**data, 'password': 'short'}).status_code == 422
    assert raw_client.post('/api/auth/login', json={**data, 'password': 'wrong'}).status_code == 401
    assert raw_client.post('/api/auth/login', json={**data, 'email': 'other@example.com'}).status_code == 401
    token = raw_client.post('/api/auth/login', json=data).json()['access_token']
    assert raw_client.get('/api/auth/me', headers={'Authorization': 'Bearer '+token}).json()['id'] == r.json()['id']


def next_session():
    from contextlib import contextmanager
    return contextmanager(app.dependency_overrides[get_db])()


def test_missing_invalid_and_expired_tokens(raw_client):
    paths = ['/api/auth/me', '/api/products', '/api/recipes', '/api/diary/entries', '/api/settings',
             '/api/analytics/daily?date=2026-11-27', '/api/analytics/history?start_date=2026-11-27&end_date=2026-11-27',
             '/api/advisor?date=2026-11-27', '/api/export?format=json']
    for path in paths:
        assert raw_client.get(path).status_code == 401
    assert raw_client.get('/api/auth/me', headers={'Authorization':'Bearer invalid'}).status_code == 401
    headers = login_account(raw_client)
    user_id = raw_client.get('/api/auth/me', headers=headers).json()['id']
    now = datetime.now(timezone.utc)
    token = jwt.encode({'sub':user_id,'iss':ISSUER,'aud':AUDIENCE,'iat':now-timedelta(hours=2), 'exp':now-timedelta(hours=1)}, SECRET, algorithm='HS256')
    assert raw_client.get('/api/auth/me', headers={'Authorization':'Bearer '+token}).status_code == 401


def test_account_isolation(raw_client):
    c = raw_client
    a, b = login_account(c, 'a@example.com'), login_account(c, 'b@example.com')
    product = c.post('/api/products', json=sample_product(), headers=a).json()['id']
    entry_data = {'product_id':product, 'date':'2026-11-27','meal':'Обід','grams':100}
    entry = c.post('/api/diary/entries',json=entry_data,headers=a).json()['id']
    recipe_data = {'name':'QA recipe','ingredients':[{'product_id':product,'grams':100}]}
    recipe = c.post('/api/recipes',json=recipe_data,headers=a).json()['id']
    for path, ident in [('/api/products',product),('/api/diary/entries',entry),('/api/recipes',recipe)]:
        assert c.get(path,headers=b).json() == []
        url = path+'/'+ident
        assert c.get(url,headers=b).status_code == 404
        assert c.patch(url,json={},headers=b).status_code == 404
        assert c.delete(url,headers=b).status_code == 404
        assert c.get(url,headers=a).status_code == 200
    assert c.post('/api/diary/entries',json=entry_data,headers=b).status_code == 404
    assert c.post('/api/recipes',json=recipe_data,headers=b).status_code == 404
    assert c.get('/api/advisor?date=2026-11-27',headers=b).json()['entry_count'] == 0
    assert c.get('/api/analytics/daily?date=2026-11-27',headers=b).json()['entry_count'] == 0
    assert c.get('/api/analytics/history?start_date=2026-11-27&end_date=2026-11-27',headers=b).json()['entry_count'] == 0
    export = c.get('/api/export?format=json',headers=b).json()
    assert export['entries'] == export['products'] == []
    assert 'Яблуко' not in c.get('/api/export?format=csv',headers=b).text
    settings = c.get('/api/settings',headers=a).json()
    changed = {**settings,'calories':settings['calories']+1}
    assert c.put('/api/settings',json=changed,headers=a).status_code == 200
    assert c.get('/api/settings',headers=b).json() == settings


def test_invalid_auth_does_not_echo_password(raw_client):
    password = 'short!'
    response = raw_client.post('/api/auth/register', json={'email':'qa@example.com','name':'QA','password':password})
    assert response.status_code == 422
    assert password not in response.text


def test_legacy_migration_preserves_unowned_rows(tmp_path):
    from sqlalchemy import create_engine, inspect
    from app.db import Base
    from app.migrations import migrate_legacy_schema
    engine = create_engine(f'sqlite:///{tmp_path / "legacy.db"}')
    with engine.begin() as conn:
        for table in ('products', 'diary_entries', 'recipes'):
            conn.exec_driver_sql(f'CREATE TABLE {table} (id VARCHAR(36) PRIMARY KEY)')
            conn.exec_driver_sql(f"INSERT INTO {table} (id) VALUES ('legacy')")
    Base.metadata.create_all(engine)
    migrate_legacy_schema(engine)
    migrate_legacy_schema(engine)
    with engine.connect() as conn:
        for table in ('products', 'diary_entries', 'recipes'):
            assert 'user_id' in {c['name'] for c in inspect(conn).get_columns(table)}
            assert conn.exec_driver_sql(f'SELECT id, user_id FROM {table}').one() == ('legacy', None)
    engine.dispose()
