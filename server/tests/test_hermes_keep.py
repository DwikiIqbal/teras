"""Tests for Hermes MCP tools for Google Keep notes."""
import json

from sqlalchemy import select

from app.hermes import confirm, tools
from app.models import AgentConfirmation, HermesMessage, KeepNote


def test_hermes_keep_create_list_search_append_toggle(session, settings):
    # Create text note and checklist note
    text_res = tools.create_note(session, settings, title="Belanja", body="Beras")
    list_res = tools.create_note(
        session,
        settings,
        title="Packing",
        checklist=["Charger", "Kabel USB"],
    )
    session.commit()

    assert text_res["status"] == "ok"
    assert list_res["status"] == "ok"
    text_id = text_res["note_id"]
    list_id = list_res["note_id"]

    text_row = session.get(KeepNote, text_id)
    list_row = session.get(KeepNote, list_id)
    assert text_row is not None and text_row.dirty is True and text_row.deleted is False
    assert list_row is not None and list_row.dirty is True and list_row.deleted is False
    assert json.loads(list_row.list_items_json) == [
        {"text": "Charger", "checked": False},
        {"text": "Kabel USB", "checked": False},
    ]

    # List active & archived notes
    active = tools.list_notes(session, settings)
    assert {n["id"] for n in active} == {text_id, list_id}
    assert tools.list_notes(session, settings, archived=True) == []

    # Search notes by body and checklist item text
    found_body = tools.search_notes(session, settings, query="beras")
    assert [n["id"] for n in found_body] == [text_id]

    found_item = tools.search_notes(session, settings, query="charger")
    assert [n["id"] for n in found_item] == [list_id]

    # Reset dirty flags to verify writes set dirty=True again
    text_row.dirty = False
    list_row.dirty = False
    session.commit()

    # Append text to text note
    appended = tools.append_note(session, settings, text_id, "Telur")
    session.commit()
    session.refresh(text_row)
    assert appended["status"] == "ok"
    assert text_row.body == "Beras\nTelur"
    assert text_row.dirty is True

    # Toggle checklist item
    toggled = tools.toggle_checklist(session, settings, list_id, 0)
    session.commit()
    session.refresh(list_row)
    assert toggled["status"] == "ok"
    assert toggled["checked"] is True
    assert list_row.dirty is True
    assert json.loads(list_row.list_items_json)[0]["checked"] is True
    assert json.loads(list_row.list_items_json)[1]["checked"] is False

    # Out-of-bounds index & non-checklist note return error
    bad_idx = tools.toggle_checklist(session, settings, list_id, 99)
    assert "error" in bad_idx
    not_list = tools.toggle_checklist(session, settings, text_id, 0)
    assert "error" in not_list


def test_hermes_delete_note_requires_confirmation(session, settings):
    note = KeepNote(
        keep_id="keep-abc",
        title="Catatan Lama",
        body="Isi sementara",
        dirty=False,
        deleted=False,
    )
    session.add(note)
    session.commit()
    note_id = note.id

    # Requesting delete only queues AgentConfirmation; note stays untouched
    queued = tools.delete_note(session, settings, note_id)
    session.commit()
    assert queued["status"] == "pending_confirmation"
    assert "Catatan Lama" in queued["summary"]

    cid = queued["confirmation_id"]
    conf = session.get(AgentConfirmation, cid)
    assert conf is not None and conf.action == "delete_note" and conf.status == "pending"
    msg = session.scalar(select(HermesMessage).where(HermesMessage.confirmation_id == cid))
    assert msg is not None and msg.kind == "confirmation"

    session.refresh(note)
    assert note.deleted is False
    assert note.dirty is False

    # Rejecting keeps note untouched
    rejected = confirm.decide(session, cid, approve=False)
    assert rejected.status == "rejected"
    session.refresh(note)
    assert note.deleted is False
    assert note.dirty is False

    # Approving soft-deletes (deleted=True, dirty=True) without hard-deleting
    queued2 = tools.delete_note(session, settings, note_id)
    session.commit()
    approved = confirm.decide(session, queued2["confirmation_id"], approve=True)
    assert approved.status == "approved"

    session.expire_all()
    still_in_db = session.get(KeepNote, note_id)
    assert still_in_db is not None
    assert still_in_db.deleted is True
    assert still_in_db.dirty is True
    assert tools.list_notes(session, settings) == []
