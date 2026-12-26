"""Tests for the Hermes chat bridge, confirmations API, and status endpoint."""
import json
from datetime import timedelta

import httpx
import pytest
from fastapi.testclient import TestClient
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.db import get_session
from app.hermes import tools
from app.main import create_app
from app.models import HermesMessage, Transaction, Wallet, utcnow


def _make_client(hermes_settings, engine, handler):
    app = create_app(hermes_settings)
    app.state.engine = engine
    app.state.hermes_http = httpx.Client(transport=httpx.MockTransport(handler))

    def _session():
        with Session(engine) as s:
            yield s

    app.dependency_overrides[get_session] = _session
    return app


def test_chat_returns_at_once_and_fills_reply(hermes_settings, engine):
    captured = {}

    def handler(request: httpx.Request) -> httpx.Response:
        captured["url"] = str(request.url)
        captured["auth"] = request.headers.get("Authorization")
        captured["session"] = request.headers.get("X-Hermes-Session-Id")
        captured["body"] = json.loads(request.content.decode("utf-8"))
        return httpx.Response(
            200,
            json={"choices": [{"message": {"role": "assistant", "content": "Pengeluaran minggu ini Rp150.000."}}]},
        )

    app = _make_client(hermes_settings, engine, handler)
    headers = {"Authorization": "Bearer test-token"}
    with TestClient(app) as c:
        resp = c.post("/v1/hermes/chat", json={"text": "Halo Hermes"}, headers=headers)
        assert resp.status_code == 201, resp.text
        created = resp.json()
        assert len(created) == 2
        assert created[0]["role"] == "user"
        assert created[0]["status"] == "done"
        assert created[0]["content"] == "Halo Hermes"
        assert created[1]["role"] == "assistant"
        assert created[1]["status"] == "pending"

        msgs = c.get("/v1/hermes/messages", headers=headers).json()
        assert len(msgs) == 2
        assert msgs[1]["status"] == "done"
        assert msgs[1]["content"] == "Pengeluaran minggu ini Rp150.000."

    assert captured["url"].endswith("/v1/chat/completions")
    assert captured["auth"] == "Bearer h-key"
    assert captured["session"].startswith("teras-session-")
    assert captured["body"]["model"] == "hermes-agent"
    assert captured["body"]["messages"] == [{"role": "user", "content": "Halo Hermes"}]


def test_chat_error_when_hermes_down(hermes_settings, engine):
    def handler(request: httpx.Request) -> httpx.Response:
        raise httpx.ConnectError("connection refused", request=request)

    app = _make_client(hermes_settings, engine, handler)
    headers = {"Authorization": "Bearer test-token"}
    with TestClient(app) as c:
        resp = c.post("/v1/hermes/chat", json={"text": "Halo?"}, headers=headers)
        assert resp.status_code == 201
        assert resp.json()[1]["status"] == "pending"

        msgs = c.get("/v1/hermes/messages", headers=headers).json()
        assert msgs[1]["status"] == "error"
        assert msgs[1]["content"] == "Hermes belum bisa dihubungi. Coba lagi sebentar lagi."


def test_stale_pending_becomes_error(hermes_settings, engine, session):
    stale = HermesMessage(
        role="assistant",
        kind="text",
        content="",
        status="pending",
        created_at=utcnow() - timedelta(seconds=300),
    )
    session.add(stale)
    session.commit()
    stale_id = stale.id

    app = _make_client(hermes_settings, engine, lambda r: httpx.Response(200))
    headers = {"Authorization": "Bearer test-token"}
    with TestClient(app) as c:
        msgs = c.get("/v1/hermes/messages", headers=headers).json()
        assert len(msgs) == 1
        assert msgs[0]["status"] == "error"
        assert msgs[0]["content"] == "Hermes belum bisa dihubungi. Coba lagi sebentar lagi."

    session.expire_all()
    assert session.get(HermesMessage, stale_id).status == "error"


def test_second_chat_while_pending_is_409(hermes_settings, engine, session):
    session.add(HermesMessage(role="assistant", kind="text", content="", status="pending"))
    session.commit()

    app = _make_client(hermes_settings, engine, lambda r: httpx.Response(200))
    headers = {"Authorization": "Bearer test-token"}
    with TestClient(app) as c:
        resp = c.post("/v1/hermes/chat", json={"text": "Satu lagi"}, headers=headers)
        assert resp.status_code == 409
        assert "Hermes masih menjawab" in resp.json()["detail"]


def test_messages_include_confirmation_card(hermes_settings, engine, session):
    wallet_id = session.scalar(select(Wallet.id).where(Wallet.name == "DANA"))
    tx = Transaction(
        wallet_id=wallet_id,
        direction="out",
        amount_idr=25_000,
        counterparty="WARUNG",
        kind="spending",
        occurred_at=utcnow(),
        source="manual",
    )
    session.add(tx)
    session.commit()
    res = tools.delete_transaction(session, hermes_settings, tx.id)
    session.commit()

    app = _make_client(hermes_settings, engine, lambda r: httpx.Response(200))
    headers = {"Authorization": "Bearer test-token"}
    with TestClient(app) as c:
        msgs = c.get("/v1/hermes/messages", headers=headers).json()
        assert len(msgs) == 1
        assert msgs[0]["kind"] == "confirmation"
        assert msgs[0]["confirmation"] == {
            "id": res["confirmation_id"],
            "summary": res["summary"],
            "status": "pending",
        }


def test_approve_endpoint_runs_once(hermes_settings, engine, session):
    wallet_id = session.scalar(select(Wallet.id).where(Wallet.name == "DANA"))
    tx = Transaction(
        wallet_id=wallet_id,
        direction="out",
        amount_idr=30_000,
        counterparty="KOPI",
        kind="spending",
        occurred_at=utcnow(),
        source="manual",
    )
    session.add(tx)
    session.commit()
    tx_id = tx.id
    res = tools.delete_transaction(session, hermes_settings, tx_id)
    session.commit()
    conf_id = res["confirmation_id"]

    app = _make_client(hermes_settings, engine, lambda r: httpx.Response(200))
    headers = {"Authorization": "Bearer test-token"}
    with TestClient(app) as c:
        r1 = c.post(f"/v1/hermes/confirmations/{conf_id}/approve", headers=headers)
        r2 = c.post(f"/v1/hermes/confirmations/{conf_id}/approve", headers=headers)
        r3 = c.post(f"/v1/hermes/confirmations/{conf_id}/reject", headers=headers)
        assert r1.status_code == 200
        assert r1.json() == {"id": conf_id, "status": "approved", "result": "Transaksi dihapus"}
        assert r2.status_code == 200 and r2.json()["status"] == "approved"
        assert r3.status_code == 200 and r3.json()["status"] == "approved"
        assert c.post("/v1/hermes/confirmations/999/approve", headers=headers).status_code == 404

    session.expire_all()
    assert session.get(Transaction, tx_id) is None
    status_msgs = session.scalars(select(HermesMessage).where(HermesMessage.kind == "status")).all()
    assert len(status_msgs) == 1


def test_status_endpoint(hermes_settings, engine):
    app_ok = _make_client(hermes_settings, engine, lambda r: httpx.Response(200, json={"ok": True}))
    headers = {"Authorization": "Bearer test-token"}
    with TestClient(app_ok) as c:
        assert c.get("/v1/hermes/status", headers=headers).json() == {"reachable": True}

    def down(request: httpx.Request):
        raise httpx.ConnectError("down", request=request)

    app_down = _make_client(hermes_settings, engine, down)
    with TestClient(app_down) as c:
        assert c.get("/v1/hermes/status", headers=headers).json() == {"reachable": False}


def test_hermes_routes_need_app_token(hermes_settings, engine):
    app = _make_client(hermes_settings, engine, lambda r: httpx.Response(200))
    routes = [
        ("POST", "/v1/hermes/chat", {"text": "halo"}),
        ("GET", "/v1/hermes/messages", None),
        ("POST", "/v1/hermes/confirmations/1/approve", None),
        ("POST", "/v1/hermes/confirmations/1/reject", None),
        ("GET", "/v1/hermes/status", None),
    ]
    with TestClient(app) as c:
        for method, path, body in routes:
            assert c.request(method, path, json=body).status_code == 401
            assert (
                c.request(method, path, json=body, headers={"Authorization": "Bearer tool-token"}).status_code == 401
            )
