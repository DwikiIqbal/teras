"""Add nested scan_folder table and hermes_session multi-session support

Revision ID: 0015_scan_folders_sessions
Revises: 0014_tugas_hermes_docs
Create Date: 2026-12-14
"""
from datetime import datetime, timezone

import sqlalchemy as sa
from alembic import op

revision = "0015_scan_folders_sessions"
down_revision = "0014_tugas_hermes_docs"
branch_labels = None
depends_on = None

SYSTEM_FOLDERS = (
    ("Tugas", "tugas"),
    ("Berkas", "berkas"),
    ("Pribadi", "pribadi"),
    ("Lainnya", "lainnya"),
)


def upgrade() -> None:
    now = datetime.now(timezone.utc)

    op.create_table(
        "scan_folder",
        sa.Column("id", sa.Integer(), primary_key=True),
        sa.Column("name", sa.String(80), nullable=False),
        sa.Column("slug", sa.String(80), nullable=False),
        sa.Column(
            "parent_id",
            sa.Integer(),
            sa.ForeignKey("scan_folder.id", name="fk_scan_folder_parent_id", ondelete="CASCADE"),
            nullable=True,
            index=True,
        ),
        sa.Column("path", sa.String(512), nullable=False, unique=True),
        sa.Column("is_system", sa.Boolean(), nullable=False, server_default=sa.false()),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.UniqueConstraint("parent_id", "slug", name="uq_scan_folder_parent_slug"),
    )

    conn = op.get_bind()
    for name, slug in SYSTEM_FOLDERS:
        conn.execute(
            sa.text(
                "INSERT INTO scan_folder (name, slug, parent_id, path, is_system, created_at) "
                "VALUES (:name, :slug, NULL, :path, :is_system, :created_at)"
            ),
            {
                "name": name,
                "slug": slug,
                "path": slug,
                "is_system": True,
                "created_at": now,
            },
        )

    with op.batch_alter_table("scan_doc") as batch_op:
        batch_op.alter_column(
            "folder",
            existing_type=sa.String(16),
            type_=sa.String(512),
            existing_nullable=False,
        )
        batch_op.add_column(
            sa.Column(
                "folder_id",
                sa.Integer(),
                sa.ForeignKey("scan_folder.id", name="fk_scan_doc_folder_id", ondelete="SET NULL"),
                nullable=True,
            )
        )

    conn.execute(
        sa.text(
            "UPDATE scan_doc "
            "SET folder_id = (SELECT id FROM scan_folder WHERE scan_folder.path = scan_doc.folder) "
            "WHERE folder_id IS NULL"
        )
    )

    op.create_table(
        "hermes_session",
        sa.Column("id", sa.Integer(), primary_key=True),
        sa.Column("title", sa.String(120), nullable=False, server_default="Obrolan baru"),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
    )

    conn.execute(
        sa.text(
            "INSERT INTO hermes_session (title, created_at, updated_at) "
            "VALUES (:title, :now, :now)"
        ),
        {"title": "Obrolan Utama", "now": now},
    )
    default_session_id = conn.execute(
        sa.text("SELECT id FROM hermes_session WHERE title = :title ORDER BY id ASC LIMIT 1"),
        {"title": "Obrolan Utama"},
    ).scalar_one()

    with op.batch_alter_table("hermes_message") as batch_op:
        batch_op.add_column(
            sa.Column(
                "session_id",
                sa.Integer(),
                sa.ForeignKey("hermes_session.id", name="fk_hermes_message_session_id", ondelete="CASCADE"),
                nullable=True,
            )
        )

    conn.execute(
        sa.text("UPDATE hermes_message SET session_id = :sid WHERE session_id IS NULL"),
        {"sid": default_session_id},
    )


def downgrade() -> None:
    with op.batch_alter_table("hermes_message") as batch_op:
        batch_op.drop_column("session_id")
    op.drop_table("hermes_session")

    with op.batch_alter_table("scan_doc") as batch_op:
        batch_op.drop_column("folder_id")
        batch_op.alter_column(
            "folder",
            existing_type=sa.String(512),
            type_=sa.String(16),
            existing_nullable=False,
        )
    op.drop_table("scan_folder")
