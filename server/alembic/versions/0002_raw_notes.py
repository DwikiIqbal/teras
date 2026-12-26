"""add raw_notification.user_note and 13-app wallet seeds

Revision ID: 0002_raw_notes
Revises: 0001_initial
Create Date: 2026-12-11
"""
import sqlalchemy as sa
from alembic import op

from app.models import WALLETS

revision = "0002_raw_notes"
down_revision = "0001_initial"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column("raw_notification", sa.Column("user_note", sa.Text(), nullable=True))
    conn = op.get_bind()
    existing = {row[0] for row in conn.execute(sa.text("SELECT name FROM wallet"))}
    missing = [{"name": name, "kind": kind} for name, kind in WALLETS if name not in existing]
    if missing:
        wallet_table = sa.table(
            "wallet",
            sa.column("name", sa.String(64)),
            sa.column("kind", sa.String(32)),
        )
        op.bulk_insert(wallet_table, missing)


def downgrade() -> None:
    op.drop_column("raw_notification", "user_note")
