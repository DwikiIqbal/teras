from datetime import timedelta

from app.models import AgentApproval, AgentCronJob, AgentMessage, AgentSession, utcnow


def test_agent_tables_roundtrip(session):
    cron = AgentCronJob(name="Morning Brief", cron_expr="0 7 * * *", prompt="Summarize today")
    session.add(cron)
    session.flush()

    sess = AgentSession(
        kind="cron",
        cron_job_id=cron.id,
        title="Morning Brief",
        model="flash",
        mode="hybrid",
    )
    session.add(sess)
    session.flush()

    msg = AgentMessage(
        session_id=sess.id,
        role="assistant",
        content="All good",
        thoughts_json="[]",
        tool_calls_json="[]",
    )
    appr = AgentApproval(
        session_id=sess.id,
        tool_name="run_command",
        tool_args_json='{"cmd":"ls"}',
        summary="Run ls",
        risk_level="shell",
        expires_at=utcnow() + timedelta(minutes=15),
    )
    session.add_all([msg, appr])
    session.commit()

    assert len(cron.id) == 36
    assert len(sess.id) == 36
    assert sess.status == "idle"
    assert sess.approved_tools_json == "[]"
    assert appr.status == "pending"
    assert appr.expires_at.tzinfo is not None
