from pathlib import Path

import pytest
from alembic import command
from alembic.config import Config
from fastapi.testclient import TestClient
from sqlalchemy import create_engine, inspect, text
from sqlalchemy.orm import Session

from app.config import Settings
from app.db import get_session
from app.main import create_app

PDF = b"%PDF-1.4\n%fake test pdf\n%%EOF\n"
INI = Path(__file__).resolve().parents[1] / "alembic.ini"


@pytest.fixture
def folder_client(engine, tmp_path):
    app = create_app(Settings(api_token="test-token", scan_dir=str(tmp_path)))

    def _session():
        with Session(engine) as s:
            yield s

    app.dependency_overrides[get_session] = _session
    return TestClient(app), tmp_path


def _upload(c, auth, client_id: str, folder: str, title: str = "Doc"):
    return c.post(
        "/v1/scans",
        headers=auth,
        data={"client_id": client_id, "folder": folder, "title": title, "pages": "1"},
        files={"pdf": ("a.pdf", PDF, "application/pdf")},
    )


def test_system_folders_seeded(folder_client, auth):
    c, _ = folder_client
    r = c.get("/v1/scan-folders", headers=auth)
    assert r.status_code == 200, r.text
    folders = {f["path"]: f for f in r.json()}
    for slug in ("tugas", "berkas", "pribadi", "lainnya"):
        assert slug in folders
        assert folders[slug]["is_system"] is True
        assert folders[slug]["parent_id"] is None
        assert folders[slug]["doc_count"] == 0
        assert folders[slug]["child_count"] == 0


def test_create_nested_folder_and_upload_scan(folder_client, auth):
    c, _ = folder_client
    r = c.post(
        "/v1/scan-folders",
        headers=auth,
        json={"name": "Akuntansi Lanjut A", "parent_path": "tugas"},
    )
    assert r.status_code == 200, r.text
    folder = r.json()
    assert folder["path"] == "tugas/akuntansi-lanjut-a"
    assert folder["slug"] == "akuntansi-lanjut-a"
    assert folder["is_system"] is False

    up = _upload(c, auth, "nested-1", "tugas/akuntansi-lanjut-a", "Tugas Pertemuan 1")
    assert up.status_code == 200, up.text
    doc = up.json()
    assert doc["folder"] == "tugas/akuntansi-lanjut-a"

    listed = c.get("/v1/scans", params={"folder": "tugas/akuntansi-lanjut-a"}, headers=auth)
    assert listed.status_code == 200
    assert [d["id"] for d in listed.json()] == [doc["id"]]

    # Verify counts in GET /v1/scan-folders
    all_folders = {f["path"]: f for f in c.get("/v1/scan-folders", headers=auth).json()}
    assert all_folders["tugas"]["child_count"] == 1
    assert all_folders["tugas/akuntansi-lanjut-a"]["doc_count"] == 1


def test_rejects_depth_gt_5_and_cycle_move(folder_client, auth):
    c, _ = folder_client
    all_folders = {f["path"]: f for f in c.get("/v1/scan-folders", headers=auth).json()}
    tugas_id = all_folders["tugas"]["id"]

    # System folder cannot be renamed or deleted (400)
    assert c.patch(f"/v1/scan-folders/{tugas_id}", headers=auth, json={"name": "Baru"}).status_code == 400
    assert c.delete(f"/v1/scan-folders/{tugas_id}", headers=auth).status_code == 400

    # Create levels 2, 3, 4, 5 under tugas (level 1)
    parent_id = tugas_id
    ids = [tugas_id]
    for lvl in range(2, 6):
        r = c.post("/v1/scan-folders", headers=auth, json={"name": f"Level {lvl}", "parent_id": parent_id})
        assert r.status_code == 200, r.text
        parent_id = r.json()["id"]
        ids.append(parent_id)

    # Level 6 must be rejected with 422
    r6 = c.post("/v1/scan-folders", headers=auth, json={"name": "Level 6", "parent_id": parent_id})
    assert r6.status_code == 422

    # Moving parent (level 2) into its own descendant (level 3) must be rejected with 422
    lvl2_id, lvl3_id = ids[1], ids[2]
    r_cycle = c.patch(f"/v1/scan-folders/{lvl2_id}", headers=auth, json={"parent_id": lvl3_id})
    assert r_cycle.status_code == 422

    # Moving folder into itself must also be rejected with 422
    assert c.patch(f"/v1/scan-folders/{lvl2_id}", headers=auth, json={"parent_id": lvl2_id}).status_code == 422


def test_rename_folder_updates_descendant_paths_and_scans(folder_client, auth):
    c, _ = folder_client
    parent = c.post("/v1/scan-folders", headers=auth, json={"name": "Akuntansi", "parent_path": "tugas"}).json()
    child = c.post("/v1/scan-folders", headers=auth, json={"name": "UTS", "parent_id": parent["id"]}).json()
    assert parent["path"] == "tugas/akuntansi"
    assert child["path"] == "tugas/akuntansi/uts"

    d1 = _upload(c, auth, "ren-1", "tugas/akuntansi", "Silabus").json()
    d2 = _upload(c, auth, "ren-2", "tugas/akuntansi/uts", "Soal UTS").json()

    r = c.patch(f"/v1/scan-folders/{parent['id']}", headers=auth, json={"name": "Akuntansi Lanjut"})
    assert r.status_code == 200, r.text
    assert r.json()["path"] == "tugas/akuntansi-lanjut"

    folders = {f["id"]: f for f in c.get("/v1/scan-folders", headers=auth).json()}
    assert folders[child["id"]]["path"] == "tugas/akuntansi-lanjut/uts"

    s1 = c.get("/v1/scans", params={"folder": "tugas/akuntansi-lanjut"}, headers=auth).json()
    s2 = c.get("/v1/scans", params={"folder": "tugas/akuntansi-lanjut/uts"}, headers=auth).json()
    assert [d["id"] for d in s1] == [d1["id"]]
    assert [d["id"] for d in s2] == [d2["id"]]


def test_delete_nonempty_folder_flattens_docs_zero_loss(folder_client, auth):
    c, _ = folder_client
    parent = c.post("/v1/scan-folders", headers=auth, json={"name": "Matkul", "parent_path": "tugas"}).json()
    child = c.post("/v1/scan-folders", headers=auth, json={"name": "Pertemuan 1", "parent_id": parent["id"]}).json()

    d1 = _upload(c, auth, "del-1", "tugas/matkul", "Doc Parent").json()
    d2 = _upload(c, auth, "del-2", "tugas/matkul/pertemuan-1", "Doc Child").json()

    # Without move_docs_to -> 409 Conflict
    assert c.delete(f"/v1/scan-folders/{parent['id']}", headers=auth).status_code == 409

    # Moving into deleted subtree itself -> 422
    assert (
        c.delete(
            f"/v1/scan-folders/{parent['id']}",
            params={"move_docs_to": "tugas/matkul/pertemuan-1"},
            headers=auth,
        ).status_code
        == 422
    )

    # With move_docs_to="tugas" -> 204, both docs moved to tugas, subtree deleted
    r = c.delete(f"/v1/scan-folders/{parent['id']}", params={"move_docs_to": "tugas"}, headers=auth)
    assert r.status_code == 204, r.text

    remaining_paths = {f["path"] for f in c.get("/v1/scan-folders", headers=auth).json()}
    assert "tugas/matkul" not in remaining_paths
    assert "tugas/matkul/pertemuan-1" not in remaining_paths

    tugas_docs = {d["id"] for d in c.get("/v1/scans", params={"folder": "tugas"}, headers=auth).json()}
    assert {d1["id"], d2["id"]} <= tugas_docs


def test_migration_0015_backfills_scan_folders_and_hermes_session(tmp_path, monkeypatch):
    url = f"sqlite+pysqlite:///{(tmp_path / 'm15.db').as_posix()}"
    monkeypatch.setenv("PP_DATABASE_URL", url)
    cfg = Config(str(INI))

    command.upgrade(cfg, "0014_tugas_hermes_docs")
    eng = create_engine(url)
    with eng.begin() as conn:
        conn.execute(
            text(
                "INSERT INTO scan_doc (client_id, folder, title, pages, size_bytes, created_at) "
                "VALUES ('c-old', 'tugas', 'Old Scan', 1, 100, '2026-12-12 00:00:00')"
            )
        )
        conn.execute(
            text(
                "INSERT INTO hermes_message (role, kind, content, status, created_at) "
                "VALUES ('user', 'text', 'Halo', 'done', '2026-12-12 00:00:00')"
            )
        )

    command.upgrade(cfg, "head")

    tables = set(inspect(eng).get_table_names())
    assert {"scan_folder", "hermes_session"} <= tables
    with eng.connect() as conn:
        folders = {r[0]: r[1] for r in conn.execute(text("SELECT path, id FROM scan_folder")).all()}
        assert {"tugas", "berkas", "pribadi", "lainnya"} <= set(folders)
        doc_folder_id = conn.execute(text("SELECT folder_id FROM scan_doc WHERE client_id = 'c-old'")).scalar()
        assert doc_folder_id == folders["tugas"]

        sess = conn.execute(text("SELECT id, title FROM hermes_session")).one()
        assert sess[1] == "Obrolan Utama"
        msg_sid = conn.execute(text("SELECT session_id FROM hermes_message WHERE content = 'Halo'")).scalar()
        assert msg_sid == sess[0]

    command.downgrade(cfg, "0014_tugas_hermes_docs")
    assert "scan_folder" not in set(inspect(eng).get_table_names())
    assert "hermes_session" not in set(inspect(eng).get_table_names())
    command.upgrade(cfg, "head")
    eng.dispose()
