from tests.helpers import login_account
from tests.test_measurements import sample
import pytest

PATH = '/api/measurements'
BATCH = PATH + '/batch'


def post_batch(client, rows, headers=None):
    response = client.post(BATCH, json={'measurements': rows}, headers=headers)
    assert response.status_code == 200, response.text
    return response.json()


def test_create_and_retry_batch(client):
    rows = [sample(), sample(), sample()]
    first = post_batch(client, rows)
    assert (first['created'], first['replayed'], first['conflicts']) == (3, 0, 0)
    assert [r['measurement_id'] for r in first['results']] == [r['measurement_id'] for r in rows]
    assert [r['status'] for r in first['results']] == ['created'] * 3
    second = post_batch(client, rows)
    assert (second['created'], second['replayed'], second['conflicts']) == (0, 3, 0)
    assert [r['measurement'] for r in first['results']] == [r['measurement'] for r in second['results']]
    assert len(client.get(PATH).json()) == 3
    assert client.get('/api/diary/entries').json() == []


def test_partial_delivery_and_conflict(client):
    old = sample()
    assert client.post(PATH, json=old).status_code == 201
    fresh = sample()
    result = post_batch(client, [old, fresh, {**old, 'mass_grams': 888}, sample()])
    assert (result['created'], result['replayed'], result['conflicts']) == (2, 1, 1)
    assert [r['status'] for r in result['results']] == ['replayed', 'created', 'conflict', 'created']
    assert result['results'][2]['measurement'] is None
    assert result['results'][2]['error']
    assert len(client.get(PATH).json()) == 3
    assert next(r for r in client.get(PATH).json() if r['measurement_id'] == old['measurement_id'])['mass_grams'] == old['mass_grams']
    assert client.post(PATH, json=fresh).status_code == 200


def test_duplicate_event_in_one_batch(client):
    row = sample()
    result = post_batch(client, [row, row, {**row, 'device_id': 'other-test'}])
    assert [r['status'] for r in result['results']] == ['created', 'replayed', 'conflict']
    assert len(client.get(PATH).json()) == 1


def test_batch_auth_and_isolation(raw_client):
    row = sample()
    assert raw_client.post(BATCH, json={'measurements': [row]}).status_code == 401
    a = login_account(raw_client, 'batch-a@example.com')
    b = login_account(raw_client, 'batch-b@example.com')
    first = post_batch(raw_client, [row], a)
    assert raw_client.get(PATH, headers=b).json() == []
    second = post_batch(raw_client, [row], b)
    assert second['created'] == 1
    assert first['results'][0]['measurement']['id'] != second['results'][0]['measurement']['id']
    assert len(raw_client.get(PATH, headers=a).json()) == 1
    assert len(raw_client.get(PATH, headers=b).json()) == 1


@pytest.mark.parametrize('changes', [
    {'mass_grams': 0}, {'mass_grams': -1}, {'mass_grams': '2'},
    {'mass_grams': 100001}, {'unit': 'kg'}, {'source': 'esp32'},
    {'source': 'unknown'}, {'measurement_id': 'bad'}, {'user_id': 'injected'},
])
def test_invalid_item_rejects_whole_request(client, changes):
    assert client.post(BATCH, json={'measurements': [sample(), {**sample(), **changes}]}).status_code == 422
    assert client.get(PATH).json() == []


def test_batch_size_and_extra_fields(client):
    for payload in ({'measurements': []}, {'measurements': [sample()] * 101},
                    {'measurements': [sample()], 'extra': True}):
        assert client.post(BATCH, json=payload).status_code == 422
    assert client.get(PATH).json() == []
    result = post_batch(client, [sample() for _ in range(100)])
    assert result['created'] == 100
    assert len(client.get(PATH).json()) == 100


def test_recovery_after_interrupted_batch(client, monkeypatch):
    from fastapi import HTTPException
    from app.api import measurements as api

    rows = [sample(), sample(), sample()]
    original = api.save_measurement
    calls = 0

    def interrupted(*args, **kwargs):
        nonlocal calls
        calls += 1
        if calls == 2:
            raise HTTPException(503, 'QA temporary interruption')
        return original(*args, **kwargs)

    with monkeypatch.context() as patch:
        patch.setattr(api, 'save_measurement', interrupted)
        response = client.post(BATCH, json={'measurements': rows})
        assert response.status_code == 503
    assert len(client.get(PATH).json()) == 1
    recovered = post_batch(client, rows)
    assert (recovered['created'], recovered['replayed'], recovered['conflicts']) == (2, 1, 0)
    assert len(client.get(PATH).json()) == 3
