from app import cli
from app.models import AgentConfirmation, HermesMessage, ServiceHeartbeat

_ORIG_BEAT = cli.beat


def test_confirmation_defaults_pending(session):
    c = AgentConfirmation(action="delete_transaction", params_json='{"transaction_id": 1}', summary="Hapus?")
    session.add(c)
    session.commit()
    session.refresh(c)
    assert c.status == "pending"
    assert c.decided_at is None
    assert c.result is None


def test_message_links_confirmation(session):
    c = AgentConfirmation(action="delete_goal", params_json='{"goal_id": 2}', summary="Hapus target?")
    session.add(c)
    session.flush()
    m = HermesMessage(role="assistant", kind="confirmation", content=c.summary, confirmation_id=c.id)
    session.add(m)
    session.commit()
    session.refresh(m)
    assert m.confirmation_id == c.id
    assert m.status == "done"


def test_beat_records_ok_then_error_type_only(session):
    cli.beat("gmail", session=session)
    row = session.get(ServiceHeartbeat, "gmail")
    assert row is not None and row.last_ok_at is not None and row.last_error is None

    cli.beat("gmail", ValueError("secret@x.com"), session=session)
    session.refresh(row)
    assert row.last_ok_at is not None
    assert row.last_error_at is not None
    assert row.last_error == "ValueError"
    assert "secret@x.com" not in row.last_error


def test_loop_once_beats_each_step(monkeypatch, session):
    monkeypatch.setattr(cli, "run_once", lambda: None)
    monkeypatch.setattr(cli, "run_gmail", lambda: (_ for _ in ()).throw(RuntimeError("imap down")))
    monkeypatch.setattr(cli, "run_retry_llm", lambda: 0)
    monkeypatch.setattr(cli, "beat", lambda name, err=None: _ORIG_BEAT(name, err, session=session))

    cli.loop_once()

    tasks = session.get(ServiceHeartbeat, "tasks")
    gmail = session.get(ServiceHeartbeat, "gmail")
    llm = session.get(ServiceHeartbeat, "llm")
    assert tasks is not None and tasks.last_ok_at is not None and tasks.last_error is None
    assert gmail is not None and gmail.last_error == "RuntimeError" and gmail.last_error_at is not None
    assert llm is not None and llm.last_ok_at is not None and llm.last_error is None
