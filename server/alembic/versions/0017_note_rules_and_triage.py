"""Add note rules, category ownership, notification triage and undo columns

Revision ID: 0017_note_rules_and_triage
Revises: 0016_keep_and_preferences
Create Date: 2026-12-20
"""
import sqlalchemy as sa
from alembic import op

revision = "0017_note_rules_and_triage"
down_revision = "0016_keep_and_preferences"
branch_labels = None
depends_on = None


def upgrade() -> None:
    with op.batch_alter_table("category") as b:
        b.add_column(sa.Column("created_by", sa.String(8), nullable=False, server_default="system"))
        b.add_column(sa.Column("hidden_at", sa.DateTime(timezone=True), nullable=True))
    with op.batch_alter_table("transaction") as b:
        b.add_column(sa.Column("prev_category_id", sa.Integer(), nullable=True))
        b.create_foreign_key("fk_transaction_prev_category", "category", ["prev_category_id"], ["id"])
    with op.batch_alter_table("raw_notification") as b:
        b.add_column(sa.Column("triage", sa.String(16), nullable=True))
        b.add_column(sa.Column("triage_tries", sa.Integer(), nullable=False, server_default="0"))
        b.add_column(sa.Column("triaged_at", sa.DateTime(timezone=True), nullable=True))
    with op.batch_alter_table("agent_event") as b:
        b.add_column(sa.Column("undo_category_id", sa.Integer(), nullable=True))
        b.create_foreign_key("fk_agent_event_undo_category", "category", ["undo_category_id"], ["id"])
    op.create_table(
        "note_rule",
        sa.Column("id", sa.Integer(), primary_key=True),
        sa.Column("phrase", sa.String(120), nullable=False),
        sa.Column("kind", sa.String(16), nullable=False),
        sa.Column("category_id", sa.Integer(), sa.ForeignKey("category.id"), nullable=False),
        sa.Column("created_by", sa.String(8), nullable=False),
        sa.Column("hits", sa.Integer(), nullable=False, server_default="0"),
        sa.Column("last_used_at", sa.DateTime(timezone=True), nullable=True),
        sa.UniqueConstraint("phrase", "kind", name="uq_note_rule_phrase_kind"),
    )


def downgrade() -> None:
    op.drop_table("note_rule")
    with op.batch_alter_table("agent_event") as b:
        b.drop_constraint("fk_agent_event_undo_category", type_="foreignkey")
        b.drop_column("undo_category_id")
    with op.batch_alter_table("raw_notification") as b:
        b.drop_column("triaged_at")
        b.drop_column("triage_tries")
        b.drop_column("triage")
    with op.batch_alter_table("transaction") as b:
        b.drop_constraint("fk_transaction_prev_category", type_="foreignkey")
        b.drop_column("prev_category_id")
    with op.batch_alter_table("category") as b:
        b.drop_column("hidden_at")
        b.drop_column("created_by")
