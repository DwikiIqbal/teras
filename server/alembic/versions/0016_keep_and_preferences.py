"""Add keep_note and ui_preference tables (Plan 5)

Revision ID: 0016_keep_and_preferences
Revises: 0015_scan_folders_sessions
Create Date: 2026-12-15
"""
import sqlalchemy as sa
from alembic import op

revision = "0016_keep_and_preferences"
down_revision = "0015_scan_folders_sessions"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table(
        "keep_note",
        sa.Column("id", sa.Integer(), primary_key=True),
        sa.Column("keep_id", sa.String(128), unique=True, nullable=True),
        sa.Column("title", sa.String(500), nullable=False, server_default=""),
        sa.Column("body", sa.Text(), nullable=False, server_default=""),
        sa.Column("list_items_json", sa.Text(), nullable=True),
        sa.Column("color", sa.String(32), nullable=False, server_default="DEFAULT"),
        sa.Column("pinned", sa.Boolean(), nullable=False, server_default=sa.false()),
        sa.Column("archived", sa.Boolean(), nullable=False, server_default=sa.false()),
        sa.Column("labels_json", sa.Text(), nullable=False, server_default="[]"),
        sa.Column("has_attachments", sa.Boolean(), nullable=False, server_default=sa.false()),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("dirty", sa.Boolean(), nullable=False, server_default=sa.false()),
        sa.Column("deleted", sa.Boolean(), nullable=False, server_default=sa.false()),
    )

    op.create_table(
        "ui_preference",
        sa.Column("id", sa.Integer(), primary_key=True),
        sa.Column("payload_json", sa.Text(), nullable=False, server_default="{}"),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
    )


def downgrade() -> None:
    op.drop_table("ui_preference")
    op.drop_table("keep_note")
