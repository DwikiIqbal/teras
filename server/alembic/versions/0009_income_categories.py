"""Categories get a kind; four income categories

Revision ID: 0009_income_categories
Revises: 0008_gmail
Create Date: 2026-12-12
"""
import sqlalchemy as sa
from alembic import op

revision = "0009_income_categories"
down_revision = "0008_gmail"
branch_labels = None
depends_on = None

# Copied, not imported: a migration must not change when app code changes.
INCOME = [("Gaji", "orange/main", "gaji"), ("Kiriman", "orange/peach", "kiriman"),
          ("Penjualan", "gray/stone", "penjualan"), ("Pemasukan lain", "gray/charcoal", "pemasukan")]


def upgrade() -> None:
    with op.batch_alter_table("category") as batch:
        batch.add_column(sa.Column("kind", sa.String(16), nullable=False, server_default="spending"))
    for name, colour, icon in INCOME:
        op.execute(sa.text(
            "INSERT INTO category (name, colour_token, icon, kind) SELECT :n, :c, :i, 'income' "
            "WHERE NOT EXISTS (SELECT 1 FROM category WHERE name = :n)").bindparams(n=name, c=colour, i=icon))


def downgrade() -> None:
    op.execute(sa.text("DELETE FROM category WHERE kind = 'income'"))
    with op.batch_alter_table("category") as batch:
        batch.drop_column("kind")
