"""Add Antigravity 24/7 agent tables (agent_cron_job, agent_session, agent_message, agent_approval)

Revision ID: 0018_agent_tables
Revises: 0017_note_rules_and_triage
Create Date: 2026-12-25
"""
import sqlalchemy as sa
from alembic import op

revision = "0018_agent_tables"
down_revision = "0017_note_rules_and_triage"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table(
        "agent_cron_job",
        sa.Column("id", sa.String(36), primary_key=True),
        sa.Column("name", sa.String(120), nullable=False),
        sa.Column("cron_expr", sa.String(64), nullable=False),
        sa.Column("timezone", sa.String(64), nullable=False, server_default="Asia/Jakarta"),
        sa.Column("prompt", sa.Text, nullable=False),
        sa.Column("model", sa.String(64), nullable=False, server_default="flash"),
        sa.Column("enabled", sa.Boolean, nullable=False, server_default=sa.true()),
        sa.Column("approval_policy", sa.String(32), nullable=False, server_default="safe_only"),
        sa.Column("last_run_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("last_status", sa.String(32), nullable=True),
        sa.Column("next_run_at", sa.DateTime(timezone=True), nullable=True),
    )
    op.create_table(
        "agent_session",
        sa.Column("id", sa.String(36), primary_key=True),
        sa.Column("agy_conversation_id", sa.String(128), nullable=True),
        sa.Column("kind", sa.String(16), nullable=False, server_default="chat"),
        sa.Column("cron_job_id", sa.String(36), sa.ForeignKey("agent_cron_job.id", ondelete="SET NULL"), nullable=True),
        sa.Column("title", sa.String(200), nullable=False, server_default="New Chat"),
        sa.Column("status", sa.String(32), nullable=False, server_default="idle"),
        sa.Column("model", sa.String(64), nullable=False, server_default="flash"),
        sa.Column("mode", sa.String(16), nullable=False, server_default="hybrid"),
        sa.Column("approved_tools_json", sa.Text, nullable=False, server_default="[]"),
        sa.Column("pinned", sa.Boolean, nullable=False, server_default=sa.false()),
        sa.Column("archived", sa.Boolean, nullable=False, server_default=sa.false()),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False, server_default=sa.func.now()),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False, server_default=sa.func.now()),
    )
    op.create_table(
        "agent_message",
        sa.Column("id", sa.String(36), primary_key=True),
        sa.Column("session_id", sa.String(36), sa.ForeignKey("agent_session.id", ondelete="CASCADE"), nullable=False),
        sa.Column("role", sa.String(16), nullable=False),
        sa.Column("content", sa.Text, nullable=False, server_default=""),
        sa.Column("thoughts_json", sa.Text, nullable=False, server_default="[]"),
        sa.Column("tool_calls_json", sa.Text, nullable=False, server_default="[]"),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False, server_default=sa.func.now()),
    )
    op.create_table(
        "agent_approval",
        sa.Column("id", sa.String(36), primary_key=True),
        sa.Column("session_id", sa.String(36), sa.ForeignKey("agent_session.id", ondelete="CASCADE"), nullable=False),
        sa.Column("tool_name", sa.String(128), nullable=False),
        sa.Column("tool_args_json", sa.Text, nullable=False, server_default="{}"),
        sa.Column("summary", sa.Text, nullable=False, server_default=""),
        sa.Column("risk_level", sa.String(16), nullable=False),
        sa.Column("status", sa.String(32), nullable=False, server_default="pending"),
        sa.Column("expires_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False, server_default=sa.func.now()),
        sa.Column("resolved_at", sa.DateTime(timezone=True), nullable=True),
    )


def downgrade() -> None:
    op.drop_table("agent_approval")
    op.drop_table("agent_message")
    op.drop_table("agent_session")
    op.drop_table("agent_cron_job")
