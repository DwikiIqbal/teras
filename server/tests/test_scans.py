import io

import pytest
from fastapi.testclient import TestClient
from pypdf import PdfReader, PdfWriter
from sqlalchemy.orm import Session

from app.config import Settings
from app.db import get_session
from app.main import create_app

PDF = b"%PDF-1.4\n%fake test pdf\n%%EOF\n"
JPG = b"\xff\xd8\xff\xe0fakejpeg"


@pytest.fixture
def scan_client(engine, tmp_path):
    app = create_app(Settings(api_token="test-token", scan_dir=str(tmp_path)))

    def _session():
        with Session(engine) as s:
            yield s

    app.dependency_overrides[get_session] = _session
    return TestClient(app), tmp_path


def upload(c, auth, client_id="c1", folder="tugas", title="Scan 12 Des 14.05", pdf=PDF):
    return c.post("/v1/scans", headers=auth,
                  data={"client_id": client_id, "folder": folder, "title": title, "pages": "2"},
                  files={"pdf": ("a.pdf", pdf, "application/pdf"), "thumb": ("a.jpg", JPG, "image/jpeg")})


def test_upload_then_list_and_download(scan_client, auth):
    c, _ = scan_client
    r = upload(c, auth)
    assert r.status_code == 200, r.text
    doc = r.json()
    assert doc["folder"] == "tugas" and doc["pages"] == 2 and doc["size_bytes"] == len(PDF)
    assert [d["id"] for d in c.get("/v1/scans?folder=tugas", headers=auth).json()] == [doc["id"]]
    assert c.get("/v1/scans?folder=berkas", headers=auth).json() == []
    pdf = c.get(f"/v1/scans/{doc['id']}/pdf", headers=auth)
    assert pdf.content == PDF and pdf.headers["content-type"] == "application/pdf"
    assert c.get(f"/v1/scans/{doc['id']}/thumb", headers=auth).content == JPG


def test_same_client_id_twice_is_one_row(scan_client, auth):
    c, _ = scan_client
    a = upload(c, auth).json()
    b = upload(c, auth).json()
    assert a["id"] == b["id"]
    assert len(c.get("/v1/scans", headers=auth).json()) == 1


def test_unknown_folder_422(scan_client, auth):
    c, _ = scan_client
    assert upload(c, auth, folder="rahasia").status_code == 422


def test_non_pdf_422_and_nothing_written(scan_client, auth):
    c, d = scan_client
    assert upload(c, auth, pdf=b"hello").status_code == 422
    assert list(d.iterdir()) == []


def test_oversize_413(scan_client, auth, monkeypatch):
    import app.routers.scans as mod
    monkeypatch.setattr(mod, "MAX_BYTES", 10)
    c, d = scan_client
    assert upload(c, auth).status_code == 413
    assert list(d.iterdir()) == []


def test_patch_moves_and_renames(scan_client, auth):
    c, _ = scan_client
    doc = upload(c, auth).json()
    r = c.patch(f"/v1/scans/{doc['id']}", headers=auth, json={"folder": "berkas", "title": "KTP"})
    assert r.status_code == 200 and r.json()["folder"] == "berkas" and r.json()["title"] == "KTP"
    assert c.patch(f"/v1/scans/{doc['id']}", headers=auth, json={"folder": "x"}).status_code == 422


def test_delete_removes_files(scan_client, auth):
    c, d = scan_client
    doc = upload(c, auth).json()
    assert c.delete(f"/v1/scans/{doc['id']}", headers=auth).status_code == 204
    assert list(d.iterdir()) == []
    assert c.get(f"/v1/scans/{doc['id']}/pdf", headers=auth).status_code == 404


def test_missing_file_404(scan_client, auth):
    c, d = scan_client
    doc = upload(c, auth).json()
    (d / f"{doc['id']}.jpg").unlink()
    assert c.get(f"/v1/scans/{doc['id']}/thumb", headers=auth).status_code == 404


def test_summary_counts_and_latest(scan_client, auth):
    c, _ = scan_client
    upload(c, auth, "a", "tugas")
    upload(c, auth, "b", "tugas")
    last = upload(c, auth, "c", "pribadi", "Akta").json()
    s = c.get("/v1/scans/summary", headers=auth).json()
    assert s["counts"] == {"tugas": 2, "berkas": 0, "pribadi": 1, "lainnya": 0}
    assert s["latest"]["id"] == last["id"]


def test_needs_auth(scan_client):
    c, _ = scan_client
    assert c.get("/v1/scans").status_code == 401


def test_long_title_is_truncated_not_rejected(scan_client, auth):
    c, _ = scan_client
    r = upload(c, auth, title="x" * 300)
    assert r.status_code == 200 and len(r.json()["title"]) == 200


def _real_pdf(num_pages: int = 1) -> bytes:
    w = PdfWriter()
    for _ in range(num_pages):
        w.add_blank_page(width=200, height=200)
    buf = io.BytesIO()
    w.write(buf)
    return buf.getvalue()


def test_append_pages_merges_pdf_and_updates_metadata(scan_client, auth):
    c, _ = scan_client
    doc = upload(c, auth, client_id="append-1", pdf=_real_pdf(1)).json()
    r = c.post(
        f"/v1/scans/{doc['id']}/pages",
        headers=auth,
        files={"pdf": ("extra.pdf", _real_pdf(2), "application/pdf")},
    )
    assert r.status_code == 200, r.text
    updated = r.json()
    assert updated["pages"] == 3
    assert updated["size_bytes"] > doc["size_bytes"]

    downloaded = c.get(f"/v1/scans/{doc['id']}/pdf", headers=auth).content
    assert len(PdfReader(io.BytesIO(downloaded)).pages) == 3


def test_append_pages_errors(scan_client, auth, monkeypatch):
    import app.routers.scans as mod

    c, _ = scan_client
    assert (
        c.post(
            "/v1/scans/9999/pages",
            headers=auth,
            files={"pdf": ("extra.pdf", _real_pdf(1), "application/pdf")},
        ).status_code
        == 404
    )

    doc = upload(c, auth, client_id="append-err", pdf=_real_pdf(1)).json()
    assert (
        c.post(
            f"/v1/scans/{doc['id']}/pages",
            headers=auth,
            files={"pdf": ("bad.pdf", b"not-a-pdf", "application/pdf")},
        ).status_code
        == 422
    )
    assert (
        c.post(
            f"/v1/scans/{doc['id']}/pages",
            headers=auth,
            files={"pdf": ("corrupt.pdf", b"%PDF-1.4 broken", "application/pdf")},
        ).status_code
        == 422
    )

    monkeypatch.setattr(mod, "MAX_BYTES", len(doc["id"].__str__()) + 50)
    assert (
        c.post(
            f"/v1/scans/{doc['id']}/pages",
            headers=auth,
            files={"pdf": ("extra.pdf", _real_pdf(2), "application/pdf")},
        ).status_code
        == 413
    )


def test_concurrent_duplicate_returns_existing_row(scan_client, auth, monkeypatch):
    import app.routers.scans as mod
    c, _ = scan_client
    first = upload(c, auth, client_id="dup").json()
    real = mod._existing
    calls = {"n": 0}

    def miss_once(session, client_id):
        calls["n"] += 1
        return None if calls["n"] == 1 else real(session, client_id)

    monkeypatch.setattr(mod, "_existing", miss_once)  # the other request committed after our lookup
    r = upload(c, auth, client_id="dup")
    assert r.status_code == 200 and r.json()["id"] == first["id"]
