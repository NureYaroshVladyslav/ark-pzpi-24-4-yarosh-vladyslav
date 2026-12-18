"""Advisor must report saved records, never invented diary data."""
from tests.test_analytics import client, create_product, add_entry


def test_empty_day_and_general_ideas(client):
    response = client.get('/api/advisor?date=2026-11-27')
    assert response.status_code == 200
    data = response.json()
    assert data['date'] == '2026-11-27'
    assert data['entry_count'] == data['meal_count'] == 0
    assert data['entries'] == []
    assert data['source'] == 'general_templates'
    assert len(data['ideas']) == 3


def test_advisor_reads_diary_and_respects_date(client):
    product = create_product(client)
    first = add_entry(client, product, '2026-11-27', 'Обід', 100)
    add_entry(client, product, '2026-11-27', 'Обід', 150)
    add_entry(client, product, '2026-11-26', 'Вечеря', 100)
    data = client.get('/api/advisor?date=2026-11-27').json()
    assert data['entry_count'] == 2 and data['meal_count'] == 1
    assert all(e == {'name': 'Тестовий продукт', 'meal': 'Обід'} for e in data['entries'])
    assert client.delete('/api/diary/entries/' + first).status_code == 204
    assert client.get('/api/advisor?date=2026-11-27').json()['entry_count'] == 1


def test_advisor_validates_date(client):
    assert client.get('/api/advisor').status_code == 422
    assert client.get('/api/advisor?date=invalid').status_code == 422
