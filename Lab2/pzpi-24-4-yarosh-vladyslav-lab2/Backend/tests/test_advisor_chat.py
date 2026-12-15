"""Chat API regression tests. Gemini calls are mocked; no model required."""
from unittest.mock import patch
from contextlib import contextmanager
import httpx
import pytest
from app.api import advisor
from tests.helpers import client, raw_client

URL = '/api/advisor/chat'
MESSAGES = [{'role': 'user', 'content': 'Що приготувати з рису?'}]


@pytest.fixture(autouse=True)
def api_key(monkeypatch):
    monkeypatch.setenv('GEMINI_API_KEY', 'test-key')


def mocked_reply(content='Рис з овочами.', reason='STOP'):
    return httpx.Response(200, request=httpx.Request('POST', advisor.GEMINI_URL), json={
        'candidates': [{'finishReason': reason, 'content': {'role': 'model', 'parts': [{'text': content}]}}],
    })


@contextmanager
def mock_post(**kwargs):
    with patch.object(advisor, "GeminiClient") as factory:
        post = factory.return_value.__enter__.return_value.post
        post.configure_mock(**kwargs)
        yield post


def test_chat_requires_authentication(raw_client):
    with mock_post() as post:
        assert raw_client.post(URL, json={'messages': MESSAGES}).status_code == 401
        post.assert_not_called()


def test_chat_preserves_context(client):
    messages = MESSAGES + [
        {'role': 'assistant', 'content': 'Рис з овочами.'},
        {'role': 'user', 'content': 'А без цибулі?'},
    ]
    with mock_post(return_value=mocked_reply()) as post:
        response = client.post(URL, json={'messages': messages})
    assert response.status_code == 200
    assert response.json() == {'reply': 'Рис з овочами.', 'source': 'gemini', 'model': advisor.GEMINI_MODEL}
    assert response.headers['cache-control'] == 'no-store'
    sent = post.call_args.kwargs['json']
    assert sent['systemInstruction']['parts'][0]['text'] == advisor.CHAT_SYSTEM_PROMPT
    assert [(c['role'], c['parts'][0]['text']) for c in sent['contents']] == [
        ('user', 'Що приготувати з рису?'), ('model', 'Рис з овочами.'), ('user', 'А без цибулі?')]
    assert post.call_args.kwargs['headers'] == {'x-goog-api-key': 'test-key'}
    assert 'key=' not in post.call_args.args[0]


def test_chat_without_api_key_is_unavailable(client, monkeypatch):
    monkeypatch.delenv('GEMINI_API_KEY', raising=False)
    monkeypatch.delenv('SMARTNUTRITION_GEMINI_API_KEY', raising=False)
    with mock_post() as post:
        assert client.post(URL, json={'messages': MESSAGES}).status_code == 503
        post.assert_not_called()


@pytest.mark.parametrize('messages', [[], [{'role': 'user', 'content': '  '}],
    [{'role': 'system', 'content': 'test'}], [{'role': 'assistant', 'content': 'test'}],
    MESSAGES + [{'role': 'assistant', 'content': 'test'}],
    [{'role': 'user', 'content': 'x'*3001}], MESSAGES * 14])
def test_chat_invalid_messages(client, messages):
    with mock_post() as post:
        assert client.post(URL, json={'messages': messages}).status_code == 422
        post.assert_not_called()


@pytest.mark.parametrize('exc,status', [(httpx.ConnectError('offline'), 503), (httpx.ReadTimeout('slow'), 504)])
def test_chat_service_errors(client, exc, status):
    with mock_post(side_effect=exc):
        assert client.post(URL, json={'messages': MESSAGES}).status_code == status


@pytest.mark.parametrize('content,reason', [('', 'STOP'), ('partial', 'MAX_TOKENS'), ('blocked', 'SAFETY')])
def test_chat_invalid_output(client, content, reason):
    with mock_post(return_value=mocked_reply(content, reason)):
        assert client.post(URL, json={'messages': MESSAGES}).status_code == 502
