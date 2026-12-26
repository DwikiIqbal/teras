"""Quick-card choice on raw notifications; confirmed flag on transactions

Revision ID: 0010_choice
Revises: 0009_income_categories
Create Date: 2026-12-12
"""
import sqlalchemy as sa
from alembic import op

revision = "0010_choice"
down_revision = "0009_income_categories"
branch_labels = None
depends_on = None


def upgrade() -> None:
    with op.batch_alter_table("raw_notification") as batch:
        batch.add_column(sa.Column("user_kind", sa.String(16), nullable=True))
        batch.add_column(sa.Column("user_category", sa.String(64), nullable=True))
        batch.add_column(sa.Column("user_target_wallet", sa.String(64), nullable=True))
        batch.add_column(sa.Column("user_amount_idr", sa.BigInteger(), nullable=True))
    with op.batch_alter_table("transaction") as batch:
        batch.add_column(sa.Column("confirmed", sa.Boolean(), nullable=False, server_default=sa.false()))


def downgrade() -> None:
    with op.batch_alter_table("transaction") as batch:
        batch.drop_column("confirmed")
    with op.batch_alter_table("raw_notification") as batch:
        for c in ("user_amount_idr", "user_target_wallet", "user_category", "user_kind"):
            batch.drop_column(c)
