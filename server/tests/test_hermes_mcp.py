"""Tests for the scoped Teras MCP server mounted at /mcp."""
from datetime import datetime, timezone

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.db import get_session
from app.main import create_app
from app.models import AgentConfirmation, Transaction, Wallet

EXPECTED_TOOLS = {
    "get_summary",
    "list_transactions",
    "search_transactions",
    "list_goals",
    "create_goal",
    "get_investments",
    "list_tasks",
    "get_task_detail",
    "service_health",
    "set_transaction_note",
    "add_cash_entry",
    "add_task",
    "complete_task",
    "send_to_phone",
    "delete_transaction",
    "delete_task",
    "delete_goal",
    "set_goal_target",
    "recategorize_merchant",
    "list_folders",
    "create_folder",
    "move_scan",
    "delete_folder",
    "list_scans",
    "read_scan",
    "list_attachments",
    "read_attachment",
    "save_document_to_arsip",
    "list_courses",
    "list_course_materials",
    "read_course_material",
    "search_web",
    "read_webpage",
    "list_notes",
    "search_notes",
    "create_note",
    "append_note",
    "toggle_checklist",
    "delete_note",
}


@pytest.fixture
def mcp_client(hermes_settings, engine):
    app = create_app(hermes_settings)
    app.state.engine = engine

    def _session():
        with Session(engine) as s:
            yield s

    app.dependency_overrides[get_session] = _session
    with TestClient(app) as c:
        yield c


def _rpc(client: TestClient, method: str, params: dict | None = None, req_id: int = 1, token: str | None = "tool-token"):
    headers = {
        "Accept": "application/json, text/event-stream",
        "Content-Type": "application/json",
    }
    if token is not None:
        headers["Authorization"] = f"Bearer {token}"
    body = {"jsonrpc": "2.0", "id": req_id, "method": method}
    if params is not None:
        body["params"] = params
    return client.post("/mcp/", json=body, headers=headers)


def _init_mcp(client: TestClient):
    resp = _rpc(
        client,
        "initialize",
        {
            "protocolVersion": "2025-03-26",
            "capabilities": {},
            "clientInfo": {"name": "test", "version": "1"},
        },
        req_id=0,
    )
    assert resp.status_code == 200, resp.text
    notif = client.post(
        "/mcp/",
        json={"jsonrpc": "2.0", "method": "notifications/initialized"},
        headers={
            "Authorization": "Bearer tool-token",
            "Accept": "application/json, text/event-stream",
            "Content-Type": "application/json",
        },
    )
    assert notif.status_code in (200, 202, 204), notif.text


def test_mcp_lists_tools(mcp_client):
    _init_mcp(mcp_client)
    resp = _rpc(mcp_client, "tools/list", {}, req_id=1)
    assert resp.status_code == 200, resp.text
    names = {t["name"] for t in resp.json()["result"]["tools"]}
    assert names == EXPECTED_TOOLS
    forbidden = ("transfer", "pay", "shell", "file")
    for name in names:
        assert not any(f in name.lower() for f in forbidden), name


def test_mcp_call_reads_summary(mcp_client, session):
    wallet_id = session.scalar(select(Wallet.id).where(Wallet.name == "DANA"))
    session.add(
        Transaction(
            wallet_id=wallet_id,
            direction="out",
            amount_idr=75_000,
            counterparty="Warung Test",
            kind="spending",
            occurred_at=datetime(2026, 12, 10, 5, 0, tzinfo=timezone.utc),
            source="manual",
        )
    )
    session.commit()

    _init_mcp(mcp_client)
    resp = _rpc(
        mcp_client,
        "tools/call",
        {"name": "get_summary", "arguments": {"period": "month", "date": "2026-12-10"}},
        req_id=2,
    )
    assert resp.status_code == 200, resp.text
    result = resp.json()["result"]
    text = "".join(c.get("text", "") for c in result["content"])
    assert "75000" in text


def test_mcp_delete_only_queues(mcp_client, session):
    wallet_id = session.scalar(select(Wallet.id).where(Wallet.name == "DANA"))
    tx = Transaction(
        wallet_id=wallet_id,
        direction="out",
        amount_idr=25_000,
        counterparty="WARUNG",
        kind="spending",
        occurred_at=datetime(2026, 12, 10, 5, 0, tzinfo=timezone.utc),
        source="manual",
    )
    session.add(tx)
    session.commit()
    tx_id = tx.id

    _init_mcp(mcp_client)
    resp = _rpc(
        mcp_client,
        "tools/call",
        {"name": "delete_transaction", "arguments": {"transaction_id": tx_id}},
        req_id=3,
    )
    assert resp.status_code == 200, resp.text
    result = resp.json()["result"]
    text = "".join(c.get("text", "") for c in result["content"])
    assert "pending_confirmation" in text

    session.expire_all()
    assert session.get(Transaction, tx_id) is not None
    conf = session.scalar(select(AgentConfirmation))
    assert conf is not None
    assert conf.status == "pending"


def test_mcp_needs_tool_token(mcp_client):
    assert _rpc(mcp_client, "tools/list", {}, token=None).status_code == 401
    assert _rpc(mcp_client, "tools/list", {}, token="test-token").status_code == 401
