"""Contextual culinary generation; no external network or production data."""
import json
from unittest.mock import patch
import httpx
import pytest
from app.api import advisor
from tests.helpers import client, raw_client, login_account
from tests.test_analytics import add_entry

URL = '/api/advisor/context'
DATE = '2026-12-12'


def product(client, name):
    response = client.post('/api/products', json={
        'name': name, 'calories_per_100g': 80, 'protein_per_100g': 2,
        'fat_per_100g': 3, 'carbs_per_100g': 10,
    })
    assert response.status_code == 201, response.text
    return response.json()['id']


def payload(ids, **kwargs):
    return {'date': DATE, 'product_ids': ids, 'cuisine': 'italian', 'share_with_ai': True, **kwargs}


def fake_output(summary, indices=None):
    content = {'summary': summary, 'ideas': [
        {'title': f'Страва {i}', 'description': 'Кулінарна ідея.', 'ingredient_numbers': indices or [1]}
        for i in range(1, 4)]}
    return httpx.Response(200, request=httpx.Request('POST', advisor.GEMINI_URL), json={
        'candidates': [{'finishReason': 'STOP', 'content': {'parts': [{'text': json.dumps(content)}]}}]})


@pytest.fixture(autouse=True)
def key(monkeypatch):
    monkeypatch.setenv('GEMINI_API_KEY', 'test-key')


def test_context_requires_auth(raw_client):
    with patch.object(advisor, 'GeminiClient') as factory:
        assert raw_client.post(URL, json=payload(['11111111-1111-4111-8111-111111111111'])).status_code == 401
        factory.assert_not_called()


def test_context_consent_and_validation(client):
    pid = product(client, 'Рис')
    with patch.object(advisor, 'GeminiClient') as factory:
        for body in [payload([pid], share_with_ai=False), payload([pid], share_with_ai='true'),
                     payload([pid, pid]), payload([]), payload([pid], cuisine='invalid'),
                     payload([pid], extra='not allowed')]:
            assert client.post(URL, json=body).status_code == 422
        factory.assert_not_called()


def test_context_owned_selection_and_minimal_prompt(client):
    pid = product(client, 'Рис')
    other = product(client, 'NOT_SELECTED_PRIVATE')
    add_entry(client, other, DATE, 'Обід', 123)
    add_entry(client, other, '2026-12-11', 'Вечеря', 123)
    summary = advisor.summary_choices(1, 1)[1]
    with patch.object(advisor, 'GeminiClient') as factory:
        post = factory.return_value.__enter__.return_value.post
        post.return_value = fake_output(summary)
        result = client.post(URL, json=payload([pid]))
        assert result.status_code == 200, result.text
        assert result.headers['cache-control'] == 'no-store'
        body = result.json()
        assert body['source'] == 'gemini' and body['summary'] == summary
        assert body['entry_count'] == body['meal_count'] == 1
        assert len(body['ideas']) == 3 and all(i['ingredients'] == ['Рис'] for i in body['ideas'])
        sent = json.loads(post.call_args.kwargs['json']['contents'][0]['parts'][0]['text'])
        assert sent == {'products': [{'number': 1, 'name': 'Рис'}], 'cuisine': 'Італійська',
                        'allowed_summaries': advisor.summary_choices(1, 1)}
        assert post.call_args.kwargs['headers'] == {'x-goog-api-key': 'test-key'}


def test_foreign_product_rejected_without_external_request(client):
    pid = product(client, 'Рис')
    second = login_account(client, 'second@example.com')
    with patch.object(advisor, 'GeminiClient') as factory:
        assert client.post(URL, json=payload([pid]), headers=second).status_code == 404
        factory.assert_not_called()


def test_context_empty_day_isolated_and_no_key(client, monkeypatch):
    p1 = product(client, 'Рис')
    add_entry(client, p1, DATE, 'Обід', 100)
    client.headers.update(login_account(client, 'second@example.com'))
    p2 = product(client, 'Томат')
    monkeypatch.delenv('GEMINI_API_KEY', raising=False)
    monkeypatch.delenv('SMARTNUTRITION_GEMINI_API_KEY', raising=False)
    with patch.object(advisor, 'GeminiClient') as factory:
        result = client.post(URL, json=payload([p2])).json()
        assert result['entry_count'] == result['meal_count'] == 0
        assert result['source'] == 'local' and result['ideas'] == []
        assert result['summary'] == advisor.summary_choices(0, 0)[0]
        factory.assert_not_called()


@pytest.mark.parametrize('mode', ['invented_summary', 'unknown_ingredient', 'offline'])
def test_context_rejects_invalid_upstream_or_uses_local_fallback(client, mode):
    pid = product(client, 'Рис')
    with patch.object(advisor, 'GeminiClient') as factory:
        post = factory.return_value.__enter__.return_value.post
        if mode == 'offline':
            post.side_effect = httpx.ConnectError('offline')
        else:
            post.return_value = fake_output('Вигаданий підсумок' if mode == 'invented_summary' else advisor.summary_choices(0, 0)[0],
                                            [2] if mode == 'unknown_ingredient' else [1])
        response = client.post(URL, json=payload([pid]))
        assert response.status_code == 200
        assert response.json()['source'] == 'local' and response.json()['ideas'] == []
        assert response.json()['summary'] == advisor.summary_choices(0, 0)[0]
