"""Gmail receipts: raw_email, imap_cursor, inbox_prompt

Revision ID: 0008_gmail
Revises: 0007_llm_tries
Create Date: 2026-12-11
"""
import sqlalchemy as sa
from alembic import op

revision = "0008_gmail"
down_revision = "0007_llm_tries"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table(
        "raw_email",
        sa.Column("id", sa.Integer(), primary_key=True),
        sa.Column("imap_uid", sa.Integer(), nullable=False),
        sa.Column("message_id", sa.String(512), nullable=False, unique=True),
        sa.Column("sender", sa.String(320), nullable=False),
        sa.Column("subject", sa.String(500), nullable=False),
        sa.Column("received_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("text_body", sa.Text(), nullable=False),
        sa.Column("html_excerpt", sa.Text(), nullable=True),
        sa.Column("original_currency", sa.String(8), nullable=True),
        sa.Column("original_amount_minor", sa.BigInteger(), nullable=True),
        sa.Column("status", sa.String(32), nullable=False, server_default="received"),
        sa.Column("transaction_id", sa.Integer(), nullable=True),
    )
    op.create_index("ix_raw_email_received_at", "raw_email", ["received_at"])
    op.create_table(
        "imap_cursor",
        sa.Column("label", sa.String(255), primary_key=True),
        sa.Column("uid_validity", sa.BigInteger(), nullable=False),
        sa.Column("last_uid", sa.BigInteger(), nullable=False),
    )
    op.create_table(
        "inbox_prompt",
        sa.Column("id", sa.Integer(), primary_key=True),
        sa.Column("transaction_id", sa.Integer(), sa.ForeignKey("transaction.id"), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("done_at", sa.DateTime(timezone=True), nullable=True),
    )
    op.execute("INSERT INTO wallet (name, kind) SELECT 'Gmail', 'other' "
               "WHERE NOT EXISTS (SELECT 1 FROM wallet WHERE name = 'Gmail')")


def downgrade() -> None:
    op.drop_table("inbox_prompt")
    op.drop_table("imap_cursor")
    op.drop_index("ix_raw_email_received_at", "raw_email")
    op.drop_table("raw_email")
