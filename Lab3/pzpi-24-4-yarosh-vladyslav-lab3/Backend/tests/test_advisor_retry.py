import httpx
import pytest

from app.api import advisor_retry as retry


@pytest.fixture
def scenario(monkeypatch):
    now = [100.0]
    sleeps = []
    calls = []
    def sleep(seconds):
        sleeps.append(seconds)
        now[0] += seconds
    monkeypatch.setattr(retry.time, 'monotonic', lambda: now[0])
    monkeypatch.setattr(retry.time, 'sleep', sleep)
    def make(outcomes):
        queue = iter(outcomes)
        def handler(request):
            calls.append(request)
            item = next(queue)
            if isinstance(item, Exception):
                raise item
            if isinstance(item, tuple):
                item, elapsed = item
                now[0] += elapsed
            return httpx.Response(item, json={'ok': True})
        def factory(**kwargs):
            return httpx.Client(transport=httpx.MockTransport(handler), **kwargs)
        return lambda: retry.post_gemini(factory, 'https://example.invalid/gemini', {'test': 1}, 'fake-test-key')
    return make, calls, sleeps


def test_success_without_retry(scenario):
    make, calls, sleeps = scenario
    assert make([200])().json() == {'ok': True}
    assert len(calls) == 1 and sleeps == []


def test_503_then_success(scenario):
    make, calls, sleeps = scenario
    assert make([503, 200])().status_code == 200
    assert len(calls) == 2 and sleeps == [2]
    assert calls[0].content == calls[1].content
    assert all(c.headers['x-goog-api-key'] == 'fake-test-key' for c in calls)


def test_two_503_then_success(scenario):
    make, calls, sleeps = scenario
    assert make([503, 503, 200])().status_code == 200
    assert len(calls) == 3 and sleeps == [2, 4]


def test_persistent_503_is_bounded(scenario):
    make, calls, sleeps = scenario
    with pytest.raises(httpx.HTTPStatusError) as err:
        make([503, 503, 503])()
    assert err.value.response.status_code == 503
    assert len(calls) == 3 and sleeps == [2, 4]


@pytest.mark.parametrize('status', [400, 401, 403, 429, 500])
def test_other_http_errors_are_not_retried(scenario, status):
    make, calls, sleeps = scenario
    with pytest.raises(httpx.HTTPStatusError) as err:
        make([status])()
    assert err.value.response.status_code == status
    assert len(calls) == 1 and sleeps == []


def test_timeout_is_not_retried(scenario):
    make, calls, sleeps = scenario
    with pytest.raises(httpx.ReadTimeout):
        make([httpx.ReadTimeout('timeout')])()
    assert len(calls) == 1 and sleeps == []


def test_no_retry_when_budget_too_small(scenario):
    make, calls, sleeps = scenario
    with pytest.raises(httpx.HTTPStatusError):
        make([(503, 55)])()
    assert len(calls) == 1 and sleeps == []
