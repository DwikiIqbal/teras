"""transactions, merchant rules, goals, investments (Plan 2 Duit)

Revision ID: 0004_duit
Revises: 0003_tugas
Create Date: 2026-12-11
"""
import sqlalchemy as sa
from alembic import op

revision = "0004_duit"
down_revision = "0003_tugas"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table(
        "goal",
        sa.Column("id", sa.Integer(), primary_key=True),
        sa.Column("type", sa.String(8), nullable=False),
        sa.Column("name", sa.String(128), nullable=False),
        sa.Column("target_idr", sa.BigInteger(), nullable=False),
        sa.Column("category_id", sa.Integer(), sa.ForeignKey("category.id"), nullable=True),
        sa.Column("deadline", sa.Date(), nullable=True),
        sa.Column("archived", sa.Boolean(), nullable=False, server_default=sa.false()),
    )
    op.create_table(
        "transaction",
        sa.Column("id", sa.Integer(), primary_key=True),
        sa.Column("wallet_id", sa.Integer(), sa.ForeignKey("wallet.id"), nullable=False),
        sa.Column("direction", sa.String(8), nullable=False),
        sa.Column("amount_idr", sa.BigInteger(), nullable=False),
        sa.Column("counterparty", sa.String(255), nullable=True),
        sa.Column("category_id", sa.Integer(), sa.ForeignKey("category.id"), nullable=True),
        sa.Column("category_source", sa.String(16), nullable=True),
        sa.Column("kind", sa.String(16), nullable=False),
        sa.Column("investment_type", sa.String(32), nullable=True),
        sa.Column("goal_id", sa.Integer(), sa.ForeignKey("goal.id"), nullable=True),
        sa.Column("occurred_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("source", sa.String(16), nullable=False),
        sa.Column("note", sa.Text(), nullable=True),
        sa.Column("transfer_pair_id", sa.Integer(), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
    )
    op.create_index("ix_transaction_occurred_at", "transaction", ["occurred_at"])
    op.create_table(
        "merchant_rule",
        sa.Column("id", sa.Integer(), primary_key=True),
        sa.Column("counterparty_norm", sa.String(255), nullable=False, unique=True),
        sa.Column("category_id", sa.Integer(), sa.ForeignKey("category.id"), nullable=True),
        sa.Column("kind", sa.String(16), nullable=True),
        sa.Column("investment_type", sa.String(32), nullable=True),
        sa.Column("created_by", sa.String(8), nullable=False),
        sa.Column("hits", sa.Integer(), nullable=False, server_default="0"),
    )
    op.create_table(
        "goal_contribution",
        sa.Column("id", sa.Integer(), primary_key=True),
        sa.Column("goal_id", sa.Integer(), sa.ForeignKey("goal.id"), nullable=False),
        sa.Column("amount_idr", sa.BigInteger(), nullable=False),
        sa.Column("date", sa.Date(), nullable=False),
        sa.Column("note", sa.Text(), nullable=True),
        sa.Column("transaction_id", sa.Integer(), sa.ForeignKey("transaction.id"), nullable=True),
    )
    op.create_table(
        "bibit_snapshot",
        sa.Column("id", sa.Integer(), primary_key=True),
        sa.Column("date", sa.Date(), nullable=False),
        sa.Column("balance_idr", sa.BigInteger(), nullable=False),
    )
    op.create_table(
        "reptile_entry",
        sa.Column("id", sa.Integer(), primary_key=True),
        sa.Column("date", sa.Date(), nullable=False),
        sa.Column("type", sa.String(16), nullable=False),
        sa.Column("amount_idr", sa.BigInteger(), nullable=False),
        sa.Column("note", sa.Text(), nullable=True),
    )


def downgrade() -> None:
    for t in ("reptile_entry", "bibit_snapshot", "goal_contribution", "merchant_rule"):
        op.drop_table(t)
    op.drop_index("ix_transaction_occurred_at", "transaction")
    op.drop_table("transaction")
    op.drop_table("goal")
