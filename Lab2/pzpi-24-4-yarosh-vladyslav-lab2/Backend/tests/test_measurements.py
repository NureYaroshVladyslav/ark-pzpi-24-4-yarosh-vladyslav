from uuid import uuid4

import pytest
from tests.helpers import login_account

PATH = '/api/measurements'


def sample():
    return {'measurement_id': str(uuid4()), 'device_id': 'bench-test-01',
            'mass_grams': 125.5, 'unit': 'g', 'source': 'simulation'}


def test_archive_create_and_read(client):
    assert client.get(PATH).json() == []
    data = sample()
    result = client.post(PATH, json=data)
    assert result.status_code == 201, result.text
    row = result.json()
    assert all(row[k] == v for k, v in data.items())
    assert row['created_at'].endswith('Z')
    assert client.get(f'{PATH}/{row["id"]}').json() == row
    assert client.get(PATH).json() == [row]


def test_idempotent_replay_and_conflict(client):
    data = sample()
    first = client.post(PATH, json=data)
    assert first.status_code == 201
    replay = client.post(PATH, json=data)
    assert replay.status_code == 200
    assert replay.json() == first.json()
    assert client.post(PATH, json={**data, 'mass_grams': 126}).status_code == 409
    assert len(client.get(PATH).json()) == 1


def test_account_isolation(raw_client):
    a = login_account(raw_client, 'scale-a@example.com')
    b = login_account(raw_client, 'scale-b@example.com')
    data = sample()
    row = raw_client.post(PATH, headers=a, json=data).json()
    assert raw_client.get(PATH, headers=b).json() == []
    assert raw_client.get(f'{PATH}/{row["id"]}', headers=b).status_code == 404
    second = raw_client.post(PATH, headers=b, json=data)
    assert second.status_code == 201
    assert second.json()['id'] != row['id']


def test_authentication_required(raw_client):
    assert raw_client.get(PATH).status_code == 401
    assert raw_client.post(PATH, json=sample()).status_code == 401


@pytest.mark.parametrize('changes', [
    {'mass_grams': 0}, {'mass_grams': -1}, {'mass_grams': 100001},
    {'mass_grams': 'NaN'}, {'unit': 'kg'}, {'source': 'unknown'},
    {'device_id': ' '}, {'measurement_id': 'bad'}, {'user_id': 'injected'},
])
def test_invalid_measurements(client, changes):
    assert client.post(PATH, json={**sample(), **changes}).status_code == 422
    assert client.get(PATH).json() == []


def test_pagination(client):
    for _ in range(3):
        assert client.post(PATH, json=sample()).status_code == 201
    first = client.get(PATH, params={'limit': 2}).json()
    second = client.get(PATH, params={'limit': 2, 'offset': 2}).json()
    assert len(first) == 2 and len(second) == 1
    assert len({r['id'] for r in first + second}) == 3
    assert client.get(PATH, params={'limit': 201}).status_code == 422
