"""Read-only analytics API regression checks with an isolated SQLite database."""



from tests.helpers import client


def create_product(client):
    result = client.post('/api/products', json={
        'name': 'Тестовий продукт', 'brand': None,
        'calories_per_100g': 80, 'protein_per_100g': 2,
        'fat_per_100g': 3, 'carbs_per_100g': 10,
    })
    assert result.status_code == 201
    return result.json()['id']


def add_entry(client, product_id, date, meal, grams):
    result = client.post('/api/diary/entries', json={
        'product_id': product_id, 'date': date, 'meal': meal, 'grams': grams,
    })
    assert result.status_code == 201, result.text
    return result.json()['id']


def test_empty_days_are_returned_without_invented_entries(client):
    day = client.get('/api/analytics/daily?date=2026-11-20')
    assert day.status_code == 200
    assert day.json() == {'date': '2026-11-20', 'entry_count': 0, 'meal_count': 0,
                          'totals': {'calories': 0, 'protein': 0, 'fat': 0, 'carbs': 0}}
    history = client.get('/api/analytics/history?start_date=2026-11-19&end_date=2026-11-21')
    assert history.status_code == 200
    body = history.json()
    assert [d['date'] for d in body['days']] == ['2026-11-19', '2026-11-20', '2026-11-21']
    assert body['active_days'] == body['entry_count'] == 0


def test_analytics_change_with_crud_and_do_not_mix_dates(client):
    product_id = create_product(client)
    first = add_entry(client, product_id, '2026-11-20', 'Сніданок', 100)
    second = add_entry(client, product_id, '2026-11-20', 'Обід', 150)
    add_entry(client, product_id, '2026-11-21', 'Обід', 200)

    day = client.get('/api/analytics/daily?date=2026-11-20').json()
    assert day['entry_count'] == 2 and day['meal_count'] == 2
    assert day['totals'] == {'calories': 200, 'protein': 5, 'fat': 7.5, 'carbs': 25}

    period = client.get('/api/analytics/history?start_date=2026-11-19&end_date=2026-11-21').json()
    assert period['entry_count'] == 3 and period['active_days'] == 2
    assert [day['entry_count'] for day in period['days']] == [0, 2, 1]
    assert period['totals']['calories'] == 360

    assert client.patch('/api/diary/entries/' + first, json={'grams': 200}).status_code == 200
    assert client.delete('/api/diary/entries/' + second).status_code == 204
    assert client.get('/api/analytics/daily?date=2026-11-20').json()['totals']['calories'] == 160
    assert client.delete('/api/products/' + product_id).status_code == 204
    # Nutrition snapshots survive removal of the catalog product.
    assert client.get('/api/analytics/history?start_date=2026-11-20&end_date=2026-11-21').json()['totals']['calories'] == 320


def test_range_validation(client):
    assert client.get('/api/analytics/history?start_date=2026-11-21&end_date=2026-11-20').status_code == 422
    assert client.get('/api/analytics/history?start_date=2025-01-01&end_date=2026-11-20').status_code == 422
    assert client.get('/api/analytics/daily?date=not-a-date').status_code == 422
    assert client.get('/api/analytics/history?start_date=2026-11-20').status_code == 422
    assert client.get('/api/analytics/history?start_date=2026-11-20&end_date=2026-11-20').status_code == 200
