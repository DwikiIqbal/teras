"""Monthly budget setting

Revision ID: 0011_budget
Revises: 0010_choice
Create Date: 2026-12-12
"""
import sqlalchemy as sa
from alembic import op

revision = "0011_budget"
down_revision = "0010_choice"
branch_labels = None
depends_on = None


def upgrade() -> None:
    with op.batch_alter_table("app_setting") as batch:
        batch.add_column(sa.Column("budget_monthly_idr", sa.BigInteger(), nullable=True))


def downgrade() -> None:
    with op.batch_alter_table("app_setting") as batch:
        batch.drop_column("budget_monthly_idr")
