"""End-to-end regression checks for newly connected website sections."""
import csv
from io import StringIO




from tests.helpers import client


def product(client, name='Банан', calories=89):
    result = client.post('/api/products', json={
        'name': name, 'brand': 'Тест', 'calories_per_100g': calories,
        'protein_per_100g': 1, 'carbs_per_100g': 2, 'fat_per_100g': 3,
    })
    assert result.status_code == 201, result.text
    return result.json()['id']


def test_recipe_crud_and_calculation_and_snapshot(client):
    banana = product(client)
    recipe = {'name': 'Бананове пюре', 'description': 'Розім’яти банан',
              'prep_minutes': 7, 'servings': 2, 'ingredients': [{'product_id': banana, 'grams': 300}]}
    created = client.post('/api/recipes', json=recipe)
    assert created.status_code == 201, created.text
    body = created.json()
    assert body['grams'] == 150
    assert body['calories'] == 134
    assert body['protein'] == 1.5 and body['carbs'] == 3 and body['fat'] == 4.5
    recipe_id = body['id']
    assert len(client.get('/api/recipes').json()) == 1
    assert client.get('/api/recipes/' + recipe_id).status_code == 200

    assert client.patch('/api/products/' + banana, json={'calories_per_100g': 500}).status_code == 200
    assert client.get('/api/recipes/' + recipe_id).json()['calories'] == 134
    assert client.patch('/api/recipes/' + recipe_id, json={'servings': 3}).json()['calories'] == 89
    assert client.patch('/api/recipes/' + recipe_id, json={
        'ingredients': [{'product_id': banana, 'grams': 300}]}).json()['calories'] == 500

    assert client.delete('/api/products/' + banana).status_code == 204
    assert client.get('/api/recipes/' + recipe_id).json()['calories'] == 500
    assert client.delete('/api/recipes/' + recipe_id).status_code == 204
    assert client.get('/api/recipes/' + recipe_id).status_code == 404
    assert client.get('/api/recipes').json() == []


def test_recipe_validation(client):
    banana = product(client)
    data = {'name': 'Тест', 'ingredients': [{'product_id': banana, 'grams': 100}]}
    assert client.post('/api/recipes', json={**data, 'name': '  '}).status_code == 422
    assert client.post('/api/recipes', json={**data, 'servings': 0}).status_code == 422
    assert client.post('/api/recipes', json={**data, 'ingredients': []}).status_code == 422
    assert client.post('/api/recipes', json={**data, 'ingredients': data['ingredients'] * 2}).status_code == 422
    assert client.post('/api/recipes', json={**data, 'ingredients': [{'product_id': 'missing', 'grams': 100}]}).status_code == 404


def test_settings_persist_and_validate(client):
    defaults = client.get('/api/settings')
    assert defaults.status_code == 200
    assert defaults.json() == {'calories': 2000, 'protein': 110, 'carbs': 240, 'fat': 67}
    goals = {'calories': 2300, 'protein': 98, 'carbs': 295, 'fat': 76}
    assert client.put('/api/settings', json=goals).json() == goals
    assert client.get('/api/settings').json() == goals
    assert client.put('/api/settings', json={**goals, 'calories': -5}).status_code == 422
    assert client.get('/api/settings').json() == goals


def test_csv_json_export_date_filter_and_existing_snapshots(client):
    banana = product(client)
    first = client.post('/api/diary/entries', json={
        'date': '2026-11-20', 'meal': 'Сніданок', 'product_id': banana, 'grams': 100,
    })
    second = client.post('/api/diary/entries', json={
        'date': '2026-11-19', 'meal': 'Обід', 'product_id': banana, 'grams': 150,
    })
    assert first.status_code == second.status_code == 201
    assert client.delete('/api/products/' + banana).status_code == 204

    response = client.get('/api/export?format=json&start_date=2026-11-20&end_date=2026-11-20')
    assert response.status_code == 200
    payload = response.json()
    assert len(payload['entries']) == 1 and payload['entries'][0]['calories'] == 89
    assert payload['products'] == []
    assert response.headers['content-disposition'].endswith('.json"')

    csv_response = client.get('/api/export?format=csv&start_date=2026-11-19&end_date=2026-11-20')
    assert csv_response.status_code == 200
    rows = list(csv.reader(StringIO(csv_response.text.lstrip('\ufeff'))))
    assert rows[0] == ['date', 'meal', 'product', 'grams', 'calories', 'protein', 'carbs', 'fat']
    assert len(rows) == 3 and rows[1][0] == '2026-11-19' and rows[2][0] == '2026-11-20'
    assert client.get('/api/export?start_date=2026-11-21&end_date=2026-11-20').status_code == 422
    assert client.get('/api/export?format=xlsx').status_code == 422


def test_export_csv_formula_injection_is_neutralized(client):
    malicious_name = '=HYPERLINK("http://invalid.example", "x")'
    pid = product(client, name=malicious_name)
    assert client.post('/api/diary/entries', json={
        'date': '2026-11-20', 'meal': 'Сніданок', 'product_id': pid, 'grams': 100,
    }).status_code == 201
    data = client.get('/api/export?format=csv').text
    assert "'=HYPERLINK" in data
