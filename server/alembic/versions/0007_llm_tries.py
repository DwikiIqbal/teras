"""Gemini attempts per transaction (retry order + give-up)

Revision ID: 0007_llm_tries
Revises: 0006_assets
Create Date: 2026-12-11
"""
import sqlalchemy as sa
from alembic import op

revision = "0007_llm_tries"
down_revision = "0006_assets"
branch_labels = None
depends_on = None


def upgrade() -> None:
    with op.batch_alter_table("transaction") as batch:
        batch.add_column(sa.Column("llm_tries", sa.Integer(), nullable=False, server_default="0"))
    # Transfers never get a category; drop them from the Gemini queue (final review finding 6).
    op.execute("UPDATE \"transaction\" SET category_source = NULL "
               "WHERE kind IN ('transfer', 'investment') AND category_source = 'pending_llm'")


def downgrade() -> None:
    with op.batch_alter_table("transaction") as batch:
        batch.drop_column("llm_tries")
