"""Optimistic concurrency and version-aware idempotency regression tests."""
from uuid import uuid4
from sqlalchemy import create_engine, text
from sqlalchemy.orm import Session
from sqlalchemy.orm.exc import StaleDataError
import pytest
from app.db import Base
from app.migrations import migrate_legacy_schema
from app.models import DiaryEntry
from tests.test_diary import _custom_entry


def create(client):
    response = client.post('/api/diary/entries', json=_custom_entry())
    assert response.status_code == 201, response.text
    entry = response.json()
    assert entry['version'] == 1
    return '/api/diary/entries/' + entry['id']


def headers(version):
    return {'X-Expected-Version': str(version), 'Idempotency-Key': str(uuid4())}


def test_stale_patch_preserves_server_and_allows_explicit_retry(client):
    path = create(client)
    assert client.patch(path, json={'grams': 200}).json()['version'] == 2
    conflict = client.patch(path, json={'grams': 150}, headers=headers(1))
    assert conflict.status_code == 409
    detail = conflict.json()['detail']
    assert detail['code'] == 'DIARY_VERSION_CONFLICT'
    assert detail['current']['grams'] == 200
    assert detail['current']['version'] == 2
    assert client.get(path).json()['grams'] == 200
    retry = client.patch(path, json={'grams': 150}, headers=headers(2))
    assert retry.status_code == 200 and retry.json()['version'] == 3
    assert retry.json()['grams'] == 150


def test_stale_delete_preserves_server_record(client):
    path = create(client)
    assert client.patch(path, json={'grams': 200}).status_code == 200
    r = client.delete(path, headers=headers(1))
    assert r.status_code == 409 and r.json()['detail']['current']['grams'] == 200
    assert client.get(path).status_code == 200
    key = headers(2)
    assert client.delete(path, headers=key).status_code == 204
    assert client.delete(path, headers=key).status_code == 204
    assert client.get(path).status_code == 404


def test_versioned_replay_does_not_mutate_again(client):
    path = create(client)
    key = headers(1)
    first = client.patch(path, json={'grams': 150}, headers=key)
    assert first.json()['version'] == 2
    assert client.patch(path, json={'grams': 200}).json()['version'] == 3
    replay = client.patch(path, json={'grams': 150}, headers=key)
    assert replay.status_code == 200 and replay.json()['version'] == 3
    assert replay.json()['grams'] == 200
    wrong = {**key, 'X-Expected-Version': '3'}
    assert client.patch(path, json={'grams': 150}, headers=wrong).status_code == 409


def test_invalid_version_and_legacy_web(client):
    path = create(client)
    assert client.patch(path, json={'grams': 150}, headers={'X-Expected-Version':'0'}).status_code == 422
    assert client.delete(path, headers={'X-Expected-Version':'bad'}).status_code == 422
    result = client.patch(path, json={'grams': 100})
    assert result.status_code == 200 and result.json()['version'] == 2
    assert client.delete(path).status_code == 204


def test_existing_sqlite_migration_preserves_record(tmp_path):
    engine = create_engine(f'sqlite:///{tmp_path / "legacy.db"}')
    try:
        Base.metadata.create_all(engine)
        with engine.begin() as conn:
            conn.execute(text('ALTER TABLE diary_entries DROP COLUMN version'))
            conn.execute(text("INSERT INTO diary_entries (id,name,meal,date,grams,calories_per_100g,protein_per_100g,fat_per_100g,carbs_per_100g,created_at) VALUES ('legacy','QA','Обід','2026-11-19',100,100,5,4,11,'2026-11-19 00:00:00')"))
        migrate_legacy_schema(engine)
        migrate_legacy_schema(engine)
        with engine.connect() as conn:
            assert conn.execute(text('SELECT id,grams,version FROM diary_entries')).one() == ('legacy',100,1)
    finally:
        engine.dispose()


def test_orm_rejects_concurrent_write(tmp_path):
    from datetime import date
    engine = create_engine(f'sqlite:///{tmp_path / "race.db"}')
    try:
        Base.metadata.create_all(engine)
        with Session(engine) as db:
            e = DiaryEntry(name='QA',meal='Обід',date=date(2026,11,19),grams=100,calories_per_100g=100,protein_per_100g=5,fat_per_100g=4,carbs_per_100g=11)
            db.add(e); db.commit(); key=e.id
        with Session(engine) as a, Session(engine) as b:
            first, second = a.get(DiaryEntry,key), b.get(DiaryEntry,key)
            first.grams=200; a.commit()
            second.grams=150
            with pytest.raises(StaleDataError):
                b.commit()
            b.rollback()
            assert b.get(DiaryEntry,key).grams == 200
    finally:
        engine.dispose()
