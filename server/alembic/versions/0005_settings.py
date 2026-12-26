"""owner settings row (Plan 2 Duit)

Revision ID: 0005_settings
Revises: 0004_duit
Create Date: 2026-12-11
"""
import sqlalchemy as sa
from alembic import op

revision = "0005_settings"
down_revision = "0004_duit"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table(
        "app_setting",
        sa.Column("id", sa.Integer(), primary_key=True),
        sa.Column("llm_enabled", sa.Boolean(), nullable=False, server_default=sa.true()),
    )


def downgrade() -> None:
    op.drop_table("app_setting")
