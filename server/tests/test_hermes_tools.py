from datetime import datetime, timedelta, timezone

import pytest
from sqlalchemy import select

from app.config import Settings
from app.hermes import confirm, tools
from app.models import (
    AgentConfirmation,
    AgentEvent,
    Category,
    Goal,
    HermesMessage,
    InboxPrompt,
    ServiceHeartbeat,
    Task,
    TaskSource,
    Transaction,
    Wallet,
)

T0 = datetime(2026, 12, 10, 5, 0, tzinfo=timezone.utc)


def _seed(session):
    w = session.scalar(select(Wallet.id).where(Wallet.name == "DANA"))
    makan = session.scalar(select(Category.id).where(Category.name == "Makan"))
    tx = Transaction(
        wallet_id=w,
        direction="out",
        amount_idr=25_000,
        counterparty="WARUNG BU SRI",
        category_id=makan,
        category_source="default",
        kind="spending",
        occurred_at=T0,
        source="manual",
    )
    manual_src = session.scalar(select(TaskSource).where(TaskSource.kind == "manual"))
    task = Task(source_id=manual_src.id, title="Kumpulkan laporan", type="manual", status="todo")
    goal = Goal(type="limit", name="Batas Makan", target_idr=500_000, category_id=makan)
    session.add_all([tx, task, goal])
    session.commit()
    return tx, task, goal


def test_read_tools_shape(session, tmp_path):
    tx, task, goal = _seed(session)
    session.add(ServiceHeartbeat(name="tasks", last_ok_at=T0))
    session.commit()
    backup_file = tmp_path / "pp-20261210.sql.gz"
    backup_file.write_bytes(b"ok")
    cfg = Settings(api_token="t", backups_dir=str(tmp_path))

    s = tools.get_summary(session, cfg, period="month", date="2026-12-10")
    assert s["spent"] == 25_000

    txs = tools.list_transactions(session, cfg, days=365, limit=10)
    assert len(txs) == 1
    assert set(txs[0]) == {"id", "occurred_at", "wallet", "direction", "amount_idr", "counterparty", "category", "kind", "note"}
    assert txs[0]["id"] == tx.id

    goals = tools.list_goals(session, cfg)
    assert len(goals) == 1 and goals[0]["id"] == goal.id and goals[0]["progress_idr"] == 25_000

    inv = tools.get_investments(session, cfg)
    assert {"bibit", "reptile", "stockbit", "emas", "movements"} <= set(inv)

    tasks = tools.list_tasks(session, cfg, state="open")
    assert len(tasks) == 1 and tasks[0]["id"] == task.id

    health = tools.service_health(session, cfg)
    assert health["db_ok"] is True
    assert health["hermes_reachable"] is True
    assert health["backup_age_hours"] is not None and health["backup_age_hours"] >= 0.0
    assert health["heartbeats"][0]["name"] == "tasks"


def test_note_tool_requeues_and_closes_prompt(session, settings):
    w = session.scalar(select(Wallet.id).where(Wallet.name == "DANA"))
    tx = Transaction(
        wallet_id=w,
        direction="out",
        amount_idr=40_000,
        counterparty="TOKO",
        category_source="default",
        kind="spending",
        occurred_at=T0,
        source="gmail",
    )
    session.add(tx)
    session.flush()
    prompt = InboxPrompt(transaction_id=tx.id, created_at=T0)
    session.add(prompt)
    session.commit()

    out = tools.set_transaction_note(session, settings, tx.id, "beli kabel")
    session.commit()
    session.refresh(tx)
    session.refresh(prompt)
    assert out == {"status": "ok", "transaction_id": tx.id, "note": "beli kabel"}
    assert tx.category_source == "pending_llm"
    assert prompt.done_at is not None


def test_cash_entry_tool(session, settings):
    ok = tools.add_cash_entry(session, settings, "makan 25rb")
    session.commit()
    assert ok["status"] == "ok" and ok["amount_idr"] == 25_000 and ok["kind"] == "spending"

    bad = tools.add_cash_entry(session, settings, "cuma teks tanpa angka")
    assert "error" in bad
    assert session.query(Transaction).count() == 1


def test_delete_tool_only_queues(session, settings):
    tx, _, _ = _seed(session)
    res = tools.delete_transaction(session, settings, tx.id)
    session.commit()

    assert res["status"] == "pending_confirmation"
    assert "−Rp25.000" in res["summary"]
    assert session.get(Transaction, tx.id) is not None
    msg = session.scalar(select(HermesMessage).where(HermesMessage.confirmation_id == res["confirmation_id"]))
    assert msg is not None and msg.kind == "confirmation" and msg.role == "assistant"


def test_delete_adjustment_refused(session, settings):
    w = session.scalar(select(Wallet.id).where(Wallet.name == "DANA"))
    tx = Transaction(wallet_id=w, direction="out", amount_idr=15_000, kind="adjustment", occurred_at=T0, source="manual")
    session.add(tx)
    session.commit()

    res = tools.delete_transaction(session, settings, tx.id)
    assert res["status"] == "refused"
    assert session.query(AgentConfirmation).count() == 0


def test_approve_executes_once(session, settings):
    tx, _, _ = _seed(session)
    queued = tools.delete_transaction(session, settings, tx.id)
    session.commit()
    cid = queued["confirmation_id"]

    c1 = confirm.decide(session, cid, approve=True)
    c2 = confirm.decide(session, cid, approve=True)
    c3 = confirm.decide(session, cid, approve=False)

    assert c1.status == c2.status == c3.status == "approved"
    assert session.get(Transaction, tx.id) is None
    statuses = session.scalars(
        select(HermesMessage).where(HermesMessage.confirmation_id == cid, HermesMessage.kind == "status")
    ).all()
    assert len(statuses) == 1
    assert statuses[0].content.startswith("Disetujui:")


def test_reject_keeps_data(session, settings):
    tx, _, _ = _seed(session)
    queued = tools.delete_transaction(session, settings, tx.id)
    session.commit()

    c = confirm.decide(session, queued["confirmation_id"], approve=False)
    assert c.status == "rejected"
    assert session.get(Transaction, tx.id) is not None
    status_msg = session.scalar(
        select(HermesMessage).where(HermesMessage.confirmation_id == c.id, HermesMessage.kind == "status")
    )
    assert status_msg is not None and status_msg.content.startswith("Ditolak:")


def test_goal_target_and_recategorize_execute_on_approve(session, settings):
    tx, _, goal = _seed(session)
    q_goal = tools.set_goal_target(session, settings, goal.id, 750_000)
    q_recat = tools.recategorize_merchant(session, settings, "WARUNG BU SRI", "Kebutuhan")
    session.commit()

    assert confirm.decide(session, q_goal["confirmation_id"], approve=True).status == "approved"
    assert confirm.decide(session, q_recat["confirmation_id"], approve=True).status == "approved"

    session.refresh(goal)
    session.refresh(tx)
    kebutuhan_id = session.scalar(select(Category.id).where(Category.name == "Kebutuhan"))
    assert goal.target_idr == 750_000
    assert tx.category_id == kebutuhan_id
    assert tx.category_source == "user"


def test_unknown_category_refused(session, settings):
    res = tools.recategorize_merchant(session, settings, "WARUNG", "KategoriFiktif")
    assert res["status"] == "refused"
    assert session.query(AgentConfirmation).count() == 0


def test_send_to_phone_creates_event_and_message(session, settings):
    res = tools.send_to_phone(session, settings, "Ringkasan pagi", "3 tugas mendekati deadline.")
    session.commit()
    ev = session.get(AgentEvent, res["event_id"])
    msg = session.get(HermesMessage, res["message_id"])
    assert ev is not None and ev.title == "Ringkasan pagi" and ev.done_at is None
    assert msg is not None and msg.role == "assistant" and "3 tugas" in msg.content


def test_unknown_confirmation_raises_lookup(session):
    with pytest.raises(LookupError):
        confirm.decide(session, 99999, approve=True)
