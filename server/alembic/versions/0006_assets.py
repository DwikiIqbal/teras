"""Money Manager import: asset balances + transaction.external_id

Revision ID: 0006_assets
Revises: 0005_settings
Create Date: 2026-12-11
"""
import sqlalchemy as sa
from alembic import op

revision = "0006_assets"
down_revision = "0005_settings"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table(
        "asset",
        sa.Column("id", sa.Integer(), primary_key=True),
        sa.Column("external_id", sa.String(80), nullable=False, unique=True),
        sa.Column("name", sa.String(128), nullable=False),
        sa.Column("group_name", sa.String(64), nullable=False),
        sa.Column("balance_idr", sa.BigInteger(), nullable=False),
        sa.Column("order_seq", sa.Integer(), nullable=False, server_default="0"),
        sa.Column("as_of", sa.DateTime(timezone=True), nullable=False),
    )
    with op.batch_alter_table("transaction") as batch:
        batch.add_column(sa.Column("external_id", sa.String(80), nullable=True))
        batch.create_unique_constraint("uq_transaction_external_id", ["external_id"])


def downgrade() -> None:
    with op.batch_alter_table("transaction") as batch:
        batch.drop_constraint("uq_transaction_external_id", type_="unique")
        batch.drop_column("external_id")
    op.drop_table("asset")
