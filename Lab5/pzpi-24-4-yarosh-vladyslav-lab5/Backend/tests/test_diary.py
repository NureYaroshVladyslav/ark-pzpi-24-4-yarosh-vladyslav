"""API integration tests on an isolated in-memory SQLite database."""
import pytest



from tests.helpers import client


def product_payload(name="Банан", kcal=89):
    return {"name": name, "brand": None, "calories_per_100g": kcal,
            "protein_per_100g": 1.1, "fat_per_100g": 0.3, "carbs_per_100g": 22.8}


def test_diary_crud_and_portion_recalculation(client):
    product = client.post('/api/products', json=product_payload()).json()
    data = {"product_id": product['id'], "date": "2026-11-19", "meal": "Сніданок", "grams": 150}
    created = client.post('/api/diary/entries', json=data)
    assert created.status_code == 201, created.text
    entry = created.json()
    assert entry['name'] == "Банан"
    assert entry['calories'] == 134 and entry['carbs'] == 34.2
    assert client.get('/api/diary/entries?date=2026-11-18').json() == []
    assert len(client.get('/api/diary/entries?date=2026-11-19').json()) == 1
    assert client.get('/api/diary/entries').json()[0]['id'] == entry['id']
    updated = client.patch('/api/diary/entries/' + entry['id'], json={"grams": 200, "meal": "Обід"})
    assert updated.status_code == 200, updated.text
    assert updated.json()['calories'] == 178
    assert updated.json()['meal'] == "Обід"
    assert client.get('/api/diary/entries/' + entry['id']).json()['grams'] == 200
    assert client.delete('/api/diary/entries/' + entry['id']).status_code == 204
    assert client.get('/api/diary/entries/' + entry['id']).status_code == 404


def test_snapshots_remain_after_product_delete(client):
    product = client.post('/api/products', json=product_payload()).json()
    created = client.post('/api/diary/entries', json={
        "product_id": product['id'], "date": "2026-11-19", "meal": "Перекус", "grams": 100,
    }).json()
    assert client.delete('/api/products/' + product['id']).status_code == 204
    stored = client.get('/api/diary/entries/' + created['id'])
    assert stored.status_code == 200 and stored.json()['name'] == 'Банан'
    assert client.patch('/api/diary/entries/' + created['id'], json={"grams": 200}).json()['calories'] == 178


def test_switching_catalog_product_updates_snapshot(client):
    banana = client.post('/api/products', json=product_payload()).json()
    apple = client.post('/api/products', json=product_payload('Яблуко', 52)).json()
    created = client.post('/api/diary/entries', json={
        'product_id': banana['id'], 'date': '2026-11-19', 'meal': 'Сніданок', 'grams': 100,
    }).json()
    result = client.patch('/api/diary/entries/' + created['id'], json={'product_id': apple['id']})
    assert result.status_code == 200 and result.json()['calories'] == 52
    assert result.json()['name'] == 'Яблуко'


def test_custom_recipe_works_without_catalog_product(client):
    r = client.post('/api/diary/entries', json={
        'custom_product': product_payload('Боул із куркою', 120),
        'date': '2026-11-19', 'meal': 'Обід', 'grams': 200,
    })
    assert r.status_code == 201, r.text
    assert r.json()['product_id'] is None and r.json()['calories'] == 240
    assert client.get('/api/products').json() == []


@pytest.mark.parametrize('bad', [
    {'date':'2026-11-19','meal':'Обід','grams':100},
    {'product_id':'missing','date':'2026-11-19','meal':'Обід','grams':100},
    {'date':'2026-11-19','meal':'Обід','grams':0, 'custom_product':product_payload()},
    {'date':'2026-11-19','meal':'Полуденок','grams':100, 'custom_product':product_payload()},
    {'date':'not-a-date','meal':'Обід','grams':100, 'custom_product':product_payload()},
])
def test_rejects_bad_diary_entries(client, bad):
    response = client.post('/api/diary/entries', json=bad)
    assert response.status_code in (404, 422)


def test_null_update_rejected_and_delete_missing(client):
    product = client.post('/api/products', json=product_payload()).json()
    entry = client.post('/api/diary/entries', json={
        'product_id': product['id'], 'date': '2026-11-19', 'meal': 'Обід', 'grams': 100,
    }).json()
    for patch in ({'grams': None}, {'meal': None}, {'date': None}, {'product_id': None}):
        assert client.patch('/api/diary/entries/'+entry['id'], json=patch).status_code == 422
    assert client.delete('/api/diary/entries/not-there').status_code == 404


# Offline synchronization: keys identify operations, not entries.
from uuid import uuid4
from tests.helpers import login_account


def _operation_headers():
    return {'Idempotency-Key': str(uuid4())}


def _custom_entry():
    return {'custom_product': product_payload('QA fixture'),
            'date': '2026-11-19', 'meal': 'Обід', 'grams': 100}


def test_create_replay_and_distinct_keys(client):
    data = _custom_entry()
    key = _operation_headers()
    first = client.post('/api/diary/entries', json=data, headers=key)
    second = client.post('/api/diary/entries', json=data, headers=key)
    assert first.status_code == second.status_code == 201
    assert first.json() == second.json()
    third = client.post('/api/diary/entries', json=data, headers=_operation_headers())
    assert third.status_code == 201 and third.json()['id'] != first.json()['id']
    assert len(client.get('/api/diary/entries').json()) == 2


def test_same_key_different_payload_or_method_conflicts(client):
    key = _operation_headers()
    first = client.post('/api/diary/entries', json=_custom_entry(), headers=key)
    path = '/api/diary/entries/' + first.json()['id']
    changed = {**_custom_entry(), 'grams': 200}
    assert client.post('/api/diary/entries', json=changed, headers=key).status_code == 409
    assert client.patch(path, json={'grams': 200}, headers=key).status_code == 409
    assert client.delete(path, headers=key).status_code == 409
    assert client.get(path).json()['grams'] == 100
    assert len(client.get('/api/diary/entries').json()) == 1


def test_patch_replay_does_not_overwrite_newer_edit(client):
    first = client.post('/api/diary/entries', json=_custom_entry())
    path = '/api/diary/entries/' + first.json()['id']
    key = _operation_headers()
    assert client.patch(path, json={'grams': 200}, headers=key).status_code == 200
    assert client.patch(path, json={'grams': 300}).status_code == 200
    replay = client.patch(path, json={'grams': 200}, headers=key)
    assert replay.status_code == 200 and replay.json()['grams'] == 300
    assert client.patch(path, json={'grams': 400}, headers=key).status_code == 409
    assert client.get(path).json()['grams'] == 300


def test_delete_replay_and_create_after_delete(client):
    create_key, delete_key = _operation_headers(), _operation_headers()
    data = _custom_entry()
    first = client.post('/api/diary/entries', json=data, headers=create_key)
    path = '/api/diary/entries/' + first.json()['id']
    assert client.delete(path, headers=delete_key).status_code == 204
    assert client.delete(path, headers=delete_key).status_code == 204
    assert client.delete(path).status_code == 404
    assert client.post('/api/diary/entries', json=data, headers=create_key).status_code == 410
    assert client.get('/api/diary/entries').json() == []


def test_keys_isolated_between_accounts(raw_client):
    first_auth = login_account(raw_client, 'first@example.com')
    second_auth = login_account(raw_client, 'second@example.com')
    key = _operation_headers()
    headers1, headers2 = {**first_auth, **key}, {**second_auth, **key}
    first = raw_client.post('/api/diary/entries', json=_custom_entry(), headers=headers1)
    second = raw_client.post('/api/diary/entries', json=_custom_entry(), headers=headers2)
    assert first.status_code == second.status_code == 201
    assert first.json()['id'] != second.json()['id']
    for auth, expected, foreign in ((first_auth, first, second), (second_auth, second, first)):
        assert [e['id'] for e in raw_client.get('/api/diary/entries', headers=auth).json()] == [expected.json()['id']]
        path = '/api/diary/entries/' + foreign.json()['id']
        assert raw_client.delete(path, headers={**auth, **_operation_headers()}).status_code == 404


def test_failed_operation_does_not_commit_receipt(client):
    key = _operation_headers()
    data = {'product_id': 'missing', 'date': '2026-11-19', 'meal': 'Обід', 'grams': 100}
    assert client.post('/api/diary/entries', json=data, headers=key).status_code == 404
    assert client.post('/api/diary/entries', json=_custom_entry(), headers=key).status_code == 201
    assert len(client.get('/api/diary/entries').json()) == 1


def test_invalid_idempotency_key(client):
    result = client.post('/api/diary/entries', json=_custom_entry(), headers={'Idempotency-Key': 'not-uuid'})
    assert result.status_code == 422
    assert client.get('/api/diary/entries').json() == []


def test_retry_after_product_removed_uses_existing_entry(client):
    product = client.post('/api/products', json=product_payload()).json()
    key = _operation_headers()
    data = {'product_id': product['id'], 'date': '2026-11-19', 'meal': 'Обід', 'grams': 100}
    first = client.post('/api/diary/entries', json=data, headers=key)
    assert first.status_code == 201
    assert client.delete('/api/products/' + product['id']).status_code == 204
    replay = client.post('/api/diary/entries', json=data, headers=key)
    assert replay.status_code == 201 and replay.json()['id'] == first.json()['id']


def test_patch_retry_after_entry_deleted(client):
    first = client.post('/api/diary/entries', json=_custom_entry())
    path = '/api/diary/entries/' + first.json()['id']
    key = _operation_headers()
    assert client.patch(path, json={'grams': 200}, headers=key).status_code == 200
    assert client.delete(path).status_code == 204
    assert client.patch(path, json={'grams': 200}, headers=key).status_code == 410


def test_parallel_retries_postgresql(client):
    import os
    from concurrent.futures import ThreadPoolExecutor
    from threading import Barrier

    if not os.environ.get('SMARTNUTRITION_TEST_DATABASE_URL'):
        pytest.skip('Parallel requests require isolated PostgreSQL test schemas')
    key = _operation_headers()
    barrier = Barrier(2)

    def submit():
        barrier.wait(timeout=10)
        return client.post('/api/diary/entries', json=_custom_entry(), headers=key)

    with ThreadPoolExecutor(max_workers=2) as pool:
        futures = [pool.submit(submit) for _ in range(2)]
        first, second = [future.result(timeout=30) for future in futures]
    assert first.status_code == second.status_code == 201
    assert first.json()['id'] == second.json()['id']
    assert len(client.get('/api/diary/entries').json()) == 1
