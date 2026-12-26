from datetime import datetime, timezone

import pytest
from sqlalchemy import select
from sqlalchemy.exc import IntegrityError

from app.models import Task, TaskSource


def test_manual_source_is_seeded(session):
    src = session.scalar(select(TaskSource).where(TaskSource.name == "Manual"))
    assert src is not None and src.kind == "manual"


def test_task_identity_is_unique_per_source(session):
    src = TaskSource(kind="moodle", name="IFLab", base_url="https://praktikum-iflab.gunadarma.ac.id")
    session.add(src)
    session.flush()
    due = datetime(2026, 12, 12, 6, 0, tzinfo=timezone.utc)
    session.add(Task(source_id=src.id, external_id="assign:7", title="A", type="assignment", due_at=due, status="todo", label="IFLab"))
    session.flush()
    session.add(Task(source_id=src.id, external_id="assign:7", title="B", type="assignment", due_at=due, status="todo", label="IFLab"))
    with pytest.raises(IntegrityError):
        session.flush()
