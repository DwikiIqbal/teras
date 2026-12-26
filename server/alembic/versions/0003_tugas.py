"""task sources and tasks (Plan 3 Tugas)

Revision ID: 0003_tugas
Revises: 0002_raw_notes
Create Date: 2026-12-11
"""
import sqlalchemy as sa
from alembic import op

revision = "0003_tugas"
down_revision = "0002_raw_notes"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table(
        "task_source",
        sa.Column("id", sa.Integer(), primary_key=True),
        sa.Column("kind", sa.String(16), nullable=False),
        sa.Column("name", sa.String(64), nullable=False, unique=True),
        sa.Column("base_url", sa.String(255), nullable=True),
        sa.Column("secret_encrypted", sa.Text(), nullable=True),
        sa.Column("moodle_userid", sa.Integer(), nullable=True),
        sa.Column("last_sync_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("last_manual_sync_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("last_attempt_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("last_error", sa.Text(), nullable=True),
    )
    op.create_table(
        "task",
        sa.Column("id", sa.Integer(), primary_key=True),
        sa.Column("source_id", sa.Integer(), sa.ForeignKey("task_source.id"), nullable=False),
        sa.Column("external_id", sa.String(128), nullable=True),
        sa.Column("course_name", sa.String(255), nullable=True),
        sa.Column("title", sa.Text(), nullable=False),
        sa.Column("type", sa.String(16), nullable=False),
        sa.Column("due_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("status", sa.String(16), nullable=False),
        sa.Column("url", sa.Text(), nullable=True),
        sa.Column("label", sa.String(16), nullable=False),
        sa.Column("completed_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
        sa.UniqueConstraint("source_id", "external_id", name="uq_task_identity"),
    )
    op.bulk_insert(
        sa.table("task_source", sa.column("kind", sa.String(16)), sa.column("name", sa.String(64))),
        [{"kind": "manual", "name": "Manual"}],
    )


def downgrade() -> None:
    op.drop_table("task")
    op.drop_table("task_source")
