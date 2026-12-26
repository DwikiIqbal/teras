"""Scanned documents

Revision ID: 0012_scan
Revises: 0011_budget
Create Date: 2026-12-12
"""
import sqlalchemy as sa
from alembic import op

revision = "0012_scan"
down_revision = "0011_budget"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table(
        "scan_doc",
        sa.Column("id", sa.Integer(), primary_key=True),
        sa.Column("client_id", sa.String(64), nullable=False, unique=True),
        sa.Column("folder", sa.String(16), nullable=False, index=True),
        sa.Column("title", sa.String(200), nullable=False),
        sa.Column("pages", sa.Integer(), nullable=False),
        sa.Column("size_bytes", sa.BigInteger(), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
    )


def downgrade() -> None:
    op.drop_table("scan_doc")
