"""Add live task submission status fields and Hermes attachment storage

Revision ID: 0014_tugas_hermes_docs
Revises: 0013_hermes
Create Date: 2026-12-12
"""
import sqlalchemy as sa
from alembic import op

revision = "0014_tugas_hermes_docs"
down_revision = "0013_hermes"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column("task", sa.Column("submission_status", sa.String(24), nullable=True))
    op.add_column("task", sa.Column("grade_text", sa.String(64), nullable=True))
    op.add_column("task", sa.Column("description", sa.Text(), nullable=True))
    op.add_column("task", sa.Column("course_id", sa.Integer(), nullable=True))

    op.create_table(
        "hermes_attachment",
        sa.Column("id", sa.Integer(), primary_key=True),
        sa.Column("filename", sa.String(255), nullable=False),
        sa.Column("content_type", sa.String(128), nullable=False),
        sa.Column("size_bytes", sa.BigInteger(), nullable=False),
        sa.Column("storage_name", sa.String(128), nullable=False),
        sa.Column("extracted_text", sa.Text(), nullable=False, server_default=""),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
    )
    with op.batch_alter_table("hermes_message") as batch_op:
        batch_op.add_column(
            sa.Column(
                "attachment_id",
                sa.Integer(),
                sa.ForeignKey("hermes_attachment.id", name="fk_hermes_message_attachment_id"),
                nullable=True,
            )
        )


def downgrade() -> None:
    with op.batch_alter_table("hermes_message") as batch_op:
        batch_op.drop_column("attachment_id")
    op.drop_table("hermes_attachment")
    op.drop_column("task", "course_id")
    op.drop_column("task", "description")
    op.drop_column("task", "grade_text")
    op.drop_column("task", "submission_status")
