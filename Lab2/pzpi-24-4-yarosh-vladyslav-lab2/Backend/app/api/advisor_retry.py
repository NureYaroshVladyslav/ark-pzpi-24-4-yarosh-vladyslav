"""Bounded retries for explicit upstream Gemini overload responses."""
import logging
import time

import httpx

logger = logging.getLogger('uvicorn.error')
RETRY_DELAYS = (2.0, 4.0)
REQUEST_BUDGET = 60.0
MIN_RETRY_WINDOW = 5.0


def post_gemini(client_factory, url: str, payload: dict, api_key: str):
    """Retry only HTTP 503; never retry ambiguous transport failures or quota errors.

    The monotonic budget limits retry scheduling; HTTPX timeouts are per phase,
    not a strict wall-clock cancellation deadline.
    """
    deadline = time.monotonic() + REQUEST_BUDGET
    for attempt in range(len(RETRY_DELAYS) + 1):
        remaining = max(0.001, deadline - time.monotonic())
        timeout = httpx.Timeout(remaining, connect=min(5.0, remaining))
        try:
            with client_factory(timeout=timeout, trust_env=False) as client:
                response = client.post(url, json=payload, headers={'x-goog-api-key': api_key})
                response.raise_for_status()
                return response
        except httpx.HTTPStatusError as exc:
            if exc.response.status_code != 503 or attempt == len(RETRY_DELAYS):
                raise
            delay = RETRY_DELAYS[attempt]
            if deadline - time.monotonic() < delay + MIN_RETRY_WINDOW:
                raise
            logger.warning('Gemini HTTP 503; retry %d/%d in %.0fs', attempt + 1, len(RETRY_DELAYS), delay)
            time.sleep(delay)
