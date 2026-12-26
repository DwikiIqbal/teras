"""initial: raw_notification, wallet, category + seed

Revision ID: 0001_initial
Revises:
Create Date: 2026-12-11
"""
import sqlalchemy as sa
from alembic import op

from app.models import CATEGORIES, WALLETS

revision = "0001_initial"
down_revision = None
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table(
        "raw_notification",
        sa.Column("id", sa.Integer, primary_key=True),
        sa.Column("package", sa.String(255), nullable=False),
        sa.Column("notification_key", sa.String(512), nullable=False),
        sa.Column("title", sa.Text, nullable=False),
        sa.Column("text", sa.Text, nullable=False),
        sa.Column("big_text", sa.Text, nullable=True),
        sa.Column("posted_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("received_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("status", sa.String(32), nullable=False),
        sa.Column("transaction_id", sa.Integer, nullable=True),
        sa.UniqueConstraint("package", "notification_key", "posted_at", name="uq_raw_identity"),
    )
    wallet = op.create_table(
        "wallet",
        sa.Column("id", sa.Integer, primary_key=True),
        sa.Column("name", sa.String(64), nullable=False, unique=True),
        sa.Column("kind", sa.String(32), nullable=False),
    )
    category = op.create_table(
        "category",
        sa.Column("id", sa.Integer, primary_key=True),
        sa.Column("name", sa.String(64), nullable=False, unique=True),
        sa.Column("colour_token", sa.String(64), nullable=False),
        sa.Column("icon", sa.String(64), nullable=False),
    )
    op.bulk_insert(wallet, [{"name": n, "kind": k} for n, k in WALLETS])
    op.bulk_insert(category, [{"name": n, "colour_token": c, "icon": i} for n, c, i in CATEGORIES])


def downgrade() -> None:
    op.drop_table("category")
    op.drop_table("wallet")
    op.drop_table("raw_notification")
