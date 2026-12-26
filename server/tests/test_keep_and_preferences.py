"""Tests for Plan 5 Task 1: KeepNote & UiPreference migration 0016, Keep sync, /v1/keep/* & /v1/preferences."""
from datetime import datetime, timezone
from pathlib import Path
from types import SimpleNamespace

from alembic import command
from alembic.config import Config
from fastapi.testclient import TestClient
from sqlalchemy import create_engine, inspect, select
from sqlalchemy.orm import Session

from app.config import Settings
from app.db import get_session
from app.keep.sync import sync_keep
from app.main import create_app
from app.models import KeepNote, ServiceHeartbeat

INI = Path(__file__).resolve().parents[1] / "alembic.ini"


class _FakeLabel:
    def __init__(self, name: str):
        self.name = name


class _FakeLabelSet:
    def __init__(self, names: list[str] | None = None):
        self._labels: dict[str, _FakeLabel] = {n: _FakeLabel(n) for n in (names or [])}

    def all(self) -> list[_FakeLabel]:
        return list(self._labels.values())

    def add(self, label: _FakeLabel) -> None:
        self._labels[label.name] = label

    def remove(self, label: _FakeLabel) -> None:
        self._labels.pop(label.name, None)


class _FakeListItem:
    def __init__(self, text: str, checked: bool = False):
        self.text = text
        self.checked = checked
        self.deleted = False

    def delete(self) -> None:
        self.deleted = True


class _FakeNote:
    def __init__(
        self,
        note_id: str,
        title: str = "",
        text: str = "",
        *,
        color: str = "DEFAULT",
        pinned: bool = False,
        archived: bool = False,
        labels: list[str] | None = None,
        blobs: list | None = None,
        updated: datetime | None = None,
    ):
        self.id = note_id
        self.title = title
        self.text = text
        self.color = color
        self.pinned = pinned
        self.archived = archived
        self.labels = _FakeLabelSet(labels)
        self.blobs = list(blobs or [])
        self.deleted = False
        self.trashed = False
        self.timestamps = SimpleNamespace(updated=updated or datetime(2026, 12, 15, 1, 0, tzinfo=timezone.utc))

    def delete(self) -> None:
        self.deleted = True


class _FakeList(_FakeNote):
    def __init__(
        self,
        note_id: str,
        title: str = "",
        items: list[tuple[str, bool]] | None = None,
        **kwargs,
    ):
        super().__init__(note_id, title=title, text="", **kwargs)
        self.items = [_FakeListItem(t, c) for t, c in (items or [])]

    def add(self, text: str, checked: bool = False) -> _FakeListItem:
        item = _FakeListItem(text, checked)
        self.items.append(item)
        return item


class _FakeKeepClient:
    def __init__(self, initial_notes: list[_FakeNote] | None = None):
        self.authenticated_with: tuple[str, str] | None = None
        self.sync_calls = 0
        self._notes: dict[str, _FakeNote] = {n.id: n for n in (initial_notes or [])}
        self._labels: dict[str, _FakeLabel] = {}
        self._next_id = 100

    def authenticate(self, email: str, master_token: str) -> None:
        self.authenticated_with = (email, master_token)

    def sync(self) -> None:
        self.sync_calls += 1

    def all(self) -> list[_FakeNote]:
        return list(self._notes.values())

    def get(self, note_id: str) -> _FakeNote | None:
        return self._notes.get(note_id)

    def findLabel(self, name: str) -> _FakeLabel | None:
        return self._labels.get(name)

    def createLabel(self, name: str) -> _FakeLabel:
        lbl = _FakeLabel(name)
        self._labels[name] = lbl
        return lbl

    def createNote(self, title: str = "", text: str = "") -> _FakeNote:
        self._next_id += 1
        n = _FakeNote(f"remote-{self._next_id}", title=title, text=text)
        self._notes[n.id] = n
        return n

    def createList(self, title: str = "", items: list[tuple[str, bool]] | None = None) -> _FakeList:
        self._next_id += 1
        n = _FakeList(f"remote-{self._next_id}", title=title, items=items)
        self._notes[n.id] = n
        return n


def test_keep_notes_crud_text_and_checklist(client, auth, session):
    # Create plain text note
    r1 = client.post(
        "/v1/keep/notes",
        headers=auth,
        json={
            "title": "Ide Skripsi",
            "body": "Bandingkan performa model ringan",
            "color": "YELLOW",
            "pinned": True,
            "labels": ["Kuliah", "Ide"],
        },
    )
    assert r1.status_code == 200
    n1 = r1.json()
    assert n1["title"] == "Ide Skripsi"
    assert n1["body"] == "Bandingkan performa model ringan"
    assert n1["list_items"] is None
    assert n1["color"] == "YELLOW"
    assert n1["pinned"] is True
    assert n1["archived"] is False
    assert n1["labels"] == ["Kuliah", "Ide"]
    assert n1["dirty"] is True

    # Create checklist note
    r2 = client.post(
        "/v1/keep/notes",
        headers=auth,
        json={
            "title": "Belanja Mingguan",
            "list_items": [
                {"text": "Telur", "checked": False},
                {"text": "Susu", "checked": True},
            ],
            "labels": ["Rumah"],
        },
    )
    assert r2.status_code == 200
    n2 = r2.json()
    assert n2["list_items"] == [
        {"text": "Telur", "checked": False},
        {"text": "Susu", "checked": True},
    ]
    assert n2["dirty"] is True

    # List active notes (pinned first)
    r_list = client.get("/v1/keep/notes", headers=auth)
    assert r_list.status_code == 200
    ids = [n["id"] for n in r_list.json()]
    assert ids == [n1["id"], n2["id"]]

    # Filter by label
    r_label = client.get("/v1/keep/notes", params={"label": "Rumah"}, headers=auth)
    assert r_label.status_code == 200
    assert [n["id"] for n in r_label.json()] == [n2["id"]]

    # Filter by search query (matches checklist item text too)
    r_q = client.get("/v1/keep/notes", params={"q": "telur"}, headers=auth)
    assert r_q.status_code == 200
    assert [n["id"] for n in r_q.json()] == [n2["id"]]

    # Archive note 2 and update its checklist
    r_patch = client.patch(
        f"/v1/keep/notes/{n2['id']}",
        headers=auth,
        json={
            "archived": True,
            "list_items": [{"text": "Telur", "checked": True}],
        },
    )
    assert r_patch.status_code == 200
    assert r_patch.json()["archived"] is True
    assert r_patch.json()["list_items"] == [{"text": "Telur", "checked": True}]
    assert r_patch.json()["dirty"] is True

    # Active vs archived listing
    active = client.get("/v1/keep/notes", params={"archived": "false"}, headers=auth).json()
    archived = client.get("/v1/keep/notes", params={"archived": "true"}, headers=auth).json()
    assert [n["id"] for n in active] == [n1["id"]]
    assert [n["id"] for n in archived] == [n2["id"]]

    # Soft delete note 1 -> 204 and sets deleted=True, dirty=True in DB
    r_del = client.delete(f"/v1/keep/notes/{n1['id']}", headers=auth)
    assert r_del.status_code == 204
    assert client.get("/v1/keep/notes", headers=auth).json() == []

    row = session.get(KeepNote, n1["id"])
    assert row is not None
    assert row.deleted is True
    assert row.dirty is True


def test_keep_sync_two_way_with_mock_client(engine):
    keep_settings = Settings(
        api_token="test-token",
        keep_email="owner@example.com",
        keep_master_token="aas_et/super-secret-token",
    )

    remote_text = _FakeNote(
        "rem-1",
        title="Catatan Remote",
        text="Isi dari Google Keep",
        color="BLUE",
        pinned=True,
        labels=["Kerja"],
        blobs=[object()],
    )
    remote_list = _FakeList(
        "rem-2",
        title="Checklist Remote",
        items=[("Kirim berkas", False), ("Bayar kos", True)],
    )
    remote_to_update = _FakeNote("rem-3", title="Lama", text="Isi lama")
    remote_to_delete = _FakeNote("rem-4", title="Hapus saya", text="Bye")

    fake_client = _FakeKeepClient([remote_text, remote_list, remote_to_update, remote_to_delete])

    with Session(engine) as s:
        # Seed local dirty creation, dirty update, and dirty delete
        s.add(
            KeepNote(
                keep_id=None,
                title="Baru Lokal",
                body="Dibuat di HP",
                color="GREEN",
                pinned=False,
                archived=False,
                labels_json='["Lokal"]',
                dirty=True,
                deleted=False,
            )
        )
        s.add(
            KeepNote(
                keep_id="rem-3",
                title="Sudah Diedit",
                body="Isi baru",
                dirty=True,
                deleted=False,
            )
        )
        s.add(
            KeepNote(
                keep_id="rem-4",
                title="Hapus saya",
                body="Bye",
                dirty=True,
                deleted=True,
            )
        )
        s.commit()

        result = sync_keep(s, keep_settings, client_factory=lambda: fake_client)
        assert result.ok is True
        assert result.pushed == 3
        assert result.pulled == 2
        assert result.error is None
        assert fake_client.authenticated_with == ("owner@example.com", "aas_et/super-secret-token")
        assert fake_client.sync_calls == 2

        # Remote mutations applied
        assert remote_to_update.title == "Sudah Diedit"
        assert remote_to_update.text == "Isi baru"
        assert remote_to_delete.deleted is True

        # Pulled notes stored locally with attachments flag & checklist
        pulled_text = s.scalar(select(KeepNote).where(KeepNote.keep_id == "rem-1"))
        assert pulled_text is not None
        assert pulled_text.title == "Catatan Remote"
        assert pulled_text.has_attachments is True
        assert pulled_text.pinned is True
        assert pulled_text.dirty is False

        pulled_list = s.scalar(select(KeepNote).where(KeepNote.keep_id == "rem-2"))
        assert pulled_list is not None
        assert pulled_list.list_items_json is not None
        assert "Kirim berkas" in pulled_list.list_items_json

        # All local notes now have dirty=False and the newly created note got a remote keep_id
        all_rows = list(s.scalars(select(KeepNote)))
        assert all(not r.dirty for r in all_rows)
        created_local = next(r for r in all_rows if r.title == "Baru Lokal")
        assert created_local.keep_id is not None and created_local.keep_id.startswith("remote-")

        # ServiceHeartbeat updated
        hb = s.get(ServiceHeartbeat, "keep")
        assert hb is not None
        assert hb.last_ok_at is not None
        assert hb.last_error is None


def test_keep_sync_graceful_degradation_on_auth_error(engine, auth):
    keep_settings = Settings(
        api_token="test-token",
        keep_email="owner@example.com",
        keep_master_token="expired-master-token",
    )

    class _FailingKeepClient:
        def authenticate(self, email: str, master_token: str) -> None:
            raise RuntimeError("BadAuthentication: token expired")

    with Session(engine) as s:
        s.add(KeepNote(keep_id="cached-1", title="Tetap Terbaca", body="Cache lokal"))
        s.commit()

    app = create_app(keep_settings)
    app.state.engine = engine
    app.state.keep_client_factory = _FailingKeepClient

    def _session():
        with Session(engine) as s:
            yield s

    app.dependency_overrides[get_session] = _session

    with TestClient(app) as c:
        r_sync = c.post("/v1/keep/sync", headers=auth)
        assert r_sync.status_code == 200
        body = r_sync.json()
        assert body["ok"] is False
        assert body["error"] is not None
        assert "keep_sync_error" in body["error"]
        assert "expired-master-token" not in str(body)

        # Heartbeat recorded error, credentials never leaked
        r_status = c.get("/v1/keep/status", headers=auth)
        assert r_status.status_code == 200
        st = r_status.json()
        assert st["configured"] is True
        assert st["last_error_at"] is not None
        assert st["last_error"] is not None
        assert "keep_sync_error" in st["last_error"]
        assert "owner@example.com" not in r_status.text
        assert "expired-master-token" not in r_status.text

        # Cached notes remain readable
        r_notes = c.get("/v1/keep/notes", headers=auth)
        assert r_notes.status_code == 200
        assert len(r_notes.json()) == 1
        assert r_notes.json()[0]["title"] == "Tetap Terbaca"


def test_preferences_get_put_roundtrip(client, auth):
    r0 = client.get("/v1/preferences", headers=auth)
    assert r0.status_code == 200
    assert r0.json() == {"payload": {}, "updated_at": None}

    prefs = {
        "theme": "dark",
        "accent": "orange",
        "tabs": ["beranda", "duit", "tugas", "keep"],
        "compact_cards": True,
    }
    r1 = client.put("/v1/preferences", headers=auth, json={"payload": prefs})
    assert r1.status_code == 200
    data = r1.json()
    assert data["payload"] == prefs
    assert data["updated_at"] is not None

    r2 = client.get("/v1/preferences", headers=auth)
    assert r2.status_code == 200
    assert r2.json()["payload"] == prefs
    assert r2.json()["updated_at"] == data["updated_at"]


def test_migration_0016_upgrade_and_downgrade(tmp_path, monkeypatch):
    url = f"sqlite+pysqlite:///{(tmp_path / 'm16.db').as_posix()}"
    monkeypatch.setenv("PP_DATABASE_URL", url)
    cfg = Config(str(INI))

    command.upgrade(cfg, "0015_scan_folders_sessions")
    eng = create_engine(url)
    assert "keep_note" not in inspect(eng).get_table_names()
    assert "ui_preference" not in inspect(eng).get_table_names()

    command.upgrade(cfg, "0016_keep_and_preferences")
    tables = set(inspect(eng).get_table_names())
    assert {"keep_note", "ui_preference"} <= tables
    keep_cols = {c["name"] for c in inspect(eng).get_columns("keep_note")}
    assert {
        "id",
        "keep_id",
        "title",
        "body",
        "list_items_json",
        "color",
        "pinned",
        "archived",
        "labels_json",
        "has_attachments",
        "updated_at",
        "dirty",
        "deleted",
    } <= keep_cols
    pref_cols = {c["name"] for c in inspect(eng).get_columns("ui_preference")}
    assert {"id", "payload_json", "updated_at"} <= pref_cols

    command.downgrade(cfg, "0015_scan_folders_sessions")
    tables_after = set(inspect(eng).get_table_names())
    assert "keep_note" not in tables_after
    assert "ui_preference" not in tables_after

    command.upgrade(cfg, "head")
    assert {"keep_note", "ui_preference"} <= set(inspect(eng).get_table_names())
    eng.dispose()
