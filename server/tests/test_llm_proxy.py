import json

import httpx
import pytest
from fastapi.testclient import TestClient
from sqlalchemy.orm import Session

from app.db import get_session
from app.main import create_app


def _make_client(hermes_settings, engine, transport):
    app = create_app(hermes_settings)
    app.state.llm_http = httpx.Client(transport=transport)

    def _session():
        with Session(engine) as s:
            yield s

    app.dependency_overrides[get_session] = _session
    return TestClient(app)


def test_models_endpoint_returns_teras(hermes_settings, engine):
    with _make_client(hermes_settings, engine, httpx.MockTransport(lambda r: httpx.Response(200))) as c:
        r = c.get("/v1/llm/models", headers={"Authorization": "Bearer tool-token"})
        assert r.status_code == 200
        assert r.json() == {"data": [{"id": "teras"}]}


def test_proxy_forces_model_and_key(hermes_settings, engine):
    seen = []

    def handler(req: httpx.Request) -> httpx.Response:
        seen.append((req.headers.get("authorization"), json.loads(req.content)))
        return httpx.Response(200, json={"id": "c1", "choices": [{"message": {"role": "assistant", "content": "ok"}}]})

    with _make_client(hermes_settings, engine, httpx.MockTransport(handler)) as c:
        r = c.post(
            "/v1/llm/chat/completions",
            headers={"Authorization": "Bearer tool-token"},
            json={"model": "heavy", "messages": [{"role": "user", "content": "hi"}]},
        )
        assert r.status_code == 200
        assert r.json()["choices"][0]["message"]["content"] == "ok"
        assert seen == [("Bearer k9", {"model": "daily", "messages": [{"role": "user", "content": "hi"}]})]


def test_proxy_falls_back_on_429_and_5xx(hermes_settings, engine):
    tried = []

    def handler(req: httpx.Request) -> httpx.Response:
        model = json.loads(req.content)["model"]
        tried.append(model)
        if len(tried) == 1:
            return httpx.Response(429, json={"error": "rate"})
        if len(tried) == 2:
            return httpx.Response(503, json={"error": "busy"})
        return httpx.Response(200, json={"model_used": model})

    with _make_client(hermes_settings, engine, httpx.MockTransport(handler)) as c:
        r = c.post(
            "/v1/llm/chat/completions",
            headers={"Authorization": "Bearer tool-token"},
            json={"model": "teras", "messages": []},
        )
        assert r.status_code == 200
        assert tried == ["daily", "oc/deepseek-v4.1-flash-free", "oc/mimo-v2.6-flash-free"]
        assert r.json() == {"model_used": "oc/mimo-v2.6-flash-free"}


def test_proxy_does_not_fall_back_on_400(hermes_settings, engine):
    tried = []

    def handler(req: httpx.Request) -> httpx.Response:
        tried.append(json.loads(req.content)["model"])
        return httpx.Response(400, json={"error": "bad request"})

    with _make_client(hermes_settings, engine, httpx.MockTransport(handler)) as c:
        r = c.post(
            "/v1/llm/chat/completions",
            headers={"Authorization": "Bearer tool-token"},
            json={"model": "teras", "messages": []},
        )
        assert r.status_code == 400
        assert r.json() == {"error": "bad request"}
        assert tried == ["daily"]


def test_proxy_streams_sse_chunks(hermes_settings, engine):
    sse = b'data: {"choices":[{"delta":{"content":"ha"}}]}\n\ndata: {"choices":[{"delta":{"content":"lo"}}]}\n\n'

    def handler(req: httpx.Request) -> httpx.Response:
        return httpx.Response(200, content=sse, headers={"content-type": "text/event-stream"})

    with _make_client(hermes_settings, engine, httpx.MockTransport(handler)) as c:
        r = c.post(
            "/v1/llm/chat/completions",
            headers={"Authorization": "Bearer tool-token"},
            json={"model": "teras", "stream": True, "messages": []},
        )
        assert r.status_code == 200
        assert "text/event-stream" in r.headers["content-type"]
        assert r.text.count("data:") == 2


def test_upstream_down_is_502(hermes_settings, engine):
    def handler(req: httpx.Request) -> httpx.Response:
        raise httpx.ConnectError("refused")

    with _make_client(hermes_settings, engine, httpx.MockTransport(handler)) as c:
        r = c.post(
            "/v1/llm/chat/completions",
            headers={"Authorization": "Bearer tool-token"},
            json={"model": "teras", "messages": []},
        )
        assert r.status_code == 502
        assert r.json() == {"error": "llm upstream unavailable"}


def test_app_token_rejected_on_llm(hermes_settings, engine):
    with _make_client(hermes_settings, engine, httpx.MockTransport(lambda r: httpx.Response(200))) as c:
        assert c.get("/v1/llm/models", headers={"Authorization": "Bearer test-token"}).status_code == 401
        assert c.post("/v1/llm/chat/completions", headers={"Authorization": "Bearer test-token"}, json={}).status_code == 401


def test_tool_token_rejected_on_app_routes(hermes_settings, engine):
    with _make_client(hermes_settings, engine, httpx.MockTransport(lambda r: httpx.Response(200))) as c:
        assert c.get("/v1/summary", headers={"Authorization": "Bearer tool-token"}).status_code == 401
