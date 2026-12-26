"""Tests for Hermes document uploads, Arsip reading/saving, Moodle course materials, SSRF web helper, and new tools."""
import io
import zipfile
from datetime import datetime, timezone
from pathlib import Path
from urllib.parse import parse_qs

import httpx
import pytest
from cryptography.fernet import Fernet
from fastapi.testclient import TestClient
from fpdf import FPDF
from pypdf import PdfReader
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.config import Settings
from app.crypto import encrypt_secret
from app.db import get_session
from app.hermes import tools
from app.main import create_app
from app.models import Goal, HermesMessage, ScanDoc, TaskSource, Transaction, Wallet


def _make_text_pdf(text: str) -> bytes:
    pdf = FPDF()
    pdf.add_page()
    pdf.set_font("Helvetica", size=12)
    pdf.multi_cell(0, 8, text)
    return bytes(pdf.output())


def _make_docx(paragraphs: list[str]) -> bytes:
    body_xml = "".join(
        f'<w:p><w:r><w:t>{p}</w:t></w:r></w:p>' for p in paragraphs
    )
    doc_xml = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">'
        f"<w:body>{body_xml}</w:body></w:document>"
    )
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w") as zf:
        zf.writestr("word/document.xml", doc_xml)
    return buf.getvalue()


def _make_pptx(slides: list[str]) -> bytes:
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w") as zf:
        for i, txt in enumerate(slides, start=1):
            slide_xml = (
                '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
                '<p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" '
                'xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">'
                f"<p:cSld><p:spTree><p:sp><p:txBody><a:p><a:r><a:t>{txt}</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld>"
                "</p:sld>"
            )
            zf.writestr(f"ppt/slides/slide{i}.xml", slide_xml)
    return buf.getvalue()


@pytest.fixture
def doc_env(engine, tmp_path):
    settings = Settings(
        api_token="test-token",
        secret_key=Fernet.generate_key().decode(),
        hermes_api_key="h-key",
        hermes_tool_token="tool-token",
        scan_dir=str(tmp_path),
    )
    app = create_app(settings)
    app.state.engine = engine

    def _session():
        with Session(engine) as s:
            yield s

    app.dependency_overrides[get_session] = _session
    with TestClient(app, headers={"Authorization": "Bearer test-token"}) as client:
        yield client, app, settings


def test_upload_attachments_and_chat_with_attachment_and_scan(doc_env, session, monkeypatch):
    client, app, settings = doc_env

    # 1. PDF upload
    pdf_bytes = _make_text_pdf("Materi Minggu 4 Algoritma")
    r_pdf = client.post(
        "/v1/hermes/attachments",
        files={"file": ("modul4.pdf", pdf_bytes, "application/pdf")},
    )
    assert r_pdf.status_code == 201, r_pdf.text
    att_pdf = r_pdf.json()
    assert "Algoritma" in att_pdf["text_preview"]

    # 2. DOCX & PPTX & TXT upload
    r_docx = client.post(
        "/v1/hermes/attachments",
        files={"file": ("tugas.docx", _make_docx(["Soal 1 Normalisasi"]), "application/vnd.openxmlformats-officedocument.wordprocessingml.document")},
    )
    assert r_docx.status_code == 201 and "Normalisasi" in r_docx.json()["text_preview"]

    r_pptx = client.post(
        "/v1/hermes/attachments",
        files={"file": ("slide.pptx", _make_pptx(["Pendahuluan AI"]), "application/vnd.openxmlformats-officedocument.presentationml.presentation")},
    )
    assert r_pptx.status_code == 201 and "Pendahuluan AI" in r_pptx.json()["text_preview"]

    # 3. Oversize > 20 MB rejected cleanly
    import app.routers.hermes as hermes_router
    monkeypatch.setattr(hermes_router, "MAX_ATTACHMENT_BYTES", 5)
    assert (
        client.post(
            "/v1/hermes/attachments",
            files={"file": ("note.txt", b"123456", "text/plain")},
        ).status_code
        == 413
    )

    # 4. Create an Arsip scan PDF on disk and verify chat attaches both attachment and scan context
    scan = ScanDoc(client_id="scan-1", folder="tugas", title="Catatan Kuliah", pages=1, size_bytes=len(pdf_bytes))
    session.add(scan)
    session.commit()
    (Path(settings.scan_dir) / f"{scan.id}.pdf").write_bytes(pdf_bytes)

    captured_prompts = []

    def hermes_handler(request: httpx.Request) -> httpx.Response:
        import json
        payload = json.loads(request.content.decode())
        captured_prompts.append(payload["messages"][0]["content"])
        return httpx.Response(200, json={"choices": [{"message": {"content": "Siap dibaca!"}}]})

    app.state.hermes_http = httpx.Client(transport=httpx.MockTransport(hermes_handler))

    chat_resp = client.post(
        "/v1/hermes/chat",
        json={"text": "Ringkas materi ini", "attachment_id": att_pdf["id"], "scan_id": scan.id},
    )
    assert chat_resp.status_code == 201, chat_resp.text
    msgs = chat_resp.json()
    assert msgs[0]["attachment"]["id"] == att_pdf["id"]
    assert msgs[0]["attachment"]["filename"] == "modul4.pdf"
    assert "Catatan Kuliah" in msgs[0]["content"]
    assert f"read_attachment(attachment_id={att_pdf['id']})" in captured_prompts[0]
    assert f"read_scan(scan_id={scan.id})" in captured_prompts[0]


def test_arsip_and_save_document_tools(doc_env, session):
    _, _, settings = doc_env
    res = tools.save_document_to_arsip(
        session,
        settings,
        title="Rangkuman Basis Data — Bab 1",
        content="# Bab 1\nNormalisasi adalah proses pengelompokan atribut.\n• Bentuk 1NF\n• Bentuk 2NF",
        folder="tugas",
    )
    session.commit()
    assert res["status"] == "ok" and res["pages"] == 1
    pdf_path = Path(settings.scan_dir) / f"{res['scan_id']}.pdf"
    assert pdf_path.is_file()
    reader = PdfReader(io.BytesIO(pdf_path.read_bytes()))
    assert len(reader.pages) == 1

    scans = tools.list_scans(session, settings, folder="tugas", query="Basis Data")
    assert len(scans) == 1 and scans[0]["id"] == res["scan_id"]

    read = tools.read_scan(session, settings, res["scan_id"])
    assert "Normalisasi" in read["text"]


def test_moodle_course_materials_and_ical_warning(doc_env, session):
    _, _, settings = doc_env
    vclass_url = "https://v-class.gunadarma.ac.id"
    iflab_url = "https://praktikum-iflab.gunadarma.ac.id"
    session.add(TaskSource(kind="moodle", name="V-Class", base_url=vclass_url, secret_encrypted=encrypt_secret("tok", settings)))
    session.add(TaskSource(kind="ical", name="IFLab", base_url=iflab_url, secret_encrypted=encrypt_secret(iflab_url + "/cal", settings)))
    session.commit()

    material_pdf = _make_text_pdf("Slide Pertemuan 3 Jaringan")

    def moodle_handler(request: httpx.Request) -> httpx.Response:
        if "pluginfile.php" in str(request.url):
            return httpx.Response(200, content=material_pdf, headers={"content-type": "application/pdf"})
        f = {k: v[0] for k, v in parse_qs(request.content.decode()).items()}
        fn = f["wsfunction"]
        if fn == "core_webservice_get_site_info":
            return httpx.Response(200, json={"userid": 7, "fullname": "Dwiki", "sitename": "V-Class"})
        if fn == "core_enrol_get_users_courses":
            return httpx.Response(200, json=[{"id": 22, "fullname": "Jaringan Komputer", "shortname": "JARKOM"}])
        if fn == "core_course_get_contents":
            return httpx.Response(200, json=[{
                "name": "Pertemuan 3",
                "summary": "<p>Routing dasar</p>",
                "modules": [{
                    "id": 301,
                    "name": "Slide 3",
                    "modname": "resource",
                    "url": f"{vclass_url}/mod/resource/view.php?id=301",
                    "description": "",
                    "contents": [{
                        "filename": "pertemuan3.pdf",
                        "fileurl": f"{vclass_url}/webservice/pluginfile.php/1/mod_resource/content/1/pertemuan3.pdf",
                        "filesize": len(material_pdf),
                        "mimetype": "application/pdf",
                    }],
                }],
            }])
        raise AssertionError(fn)

    mock_http = httpx.Client(transport=httpx.MockTransport(moodle_handler))
    listed = tools.list_courses(session, settings, http=mock_http)
    assert len(listed["courses"]) == 1 and listed["courses"][0]["name"] == "Jaringan Komputer"
    assert any("IFLab" in w and "Security Key" in w for w in listed["warnings"])

    mats = tools.list_course_materials(session, settings, "V-Class", 22, http=mock_http)
    mat_url = mats["sections"][0]["modules"][0]["materials"][0]["url"]
    content = tools.read_course_material(session, settings, "V-Class", mat_url, http=mock_http)
    assert "Slide Pertemuan 3 Jaringan" in content["text"]

    # Foreign host rejected strictly
    bad = tools.read_course_material(session, settings, "V-Class", "https://evil.example/a.pdf", http=mock_http)
    assert "error" in bad and "invalid_host" in bad["error"]


def test_web_ssrf_and_search_tools(doc_env, session, monkeypatch):
    _, _, settings = doc_env

    # SSRF targets blocked without needing external network
    for blocked in (
        "http://127.0.0.1:8787/v1/health",
        "http://192.168.0.10/secret",
        "http://169.254.169.254/latest/meta-data",
        "file:///etc/passwd",
    ):
        res = tools.read_webpage(session, settings, blocked)
        assert "error" in res

    monkeypatch.setattr("app.hermes.web.is_public_url", lambda url: url.startswith("https://docs.python.org"))

    def web_handler(request: httpx.Request) -> httpx.Response:
        if "duckduckgo.com" in str(request.url):
            html_body = (
                '<div class="result"><a class="result__a" href="https://docs.python.org/3/">Python Docs</a>'
                '<a class="result__snippet">Official docs</a></div>'
            )
            return httpx.Response(200, text=html_body)
        return httpx.Response(
            200,
            text="<html><head><title>Python Docs</title></head><body><h1>Welcome</h1><p>Read the manual.</p></body></html>",
            headers={"content-type": "text/html; charset=utf-8"},
        )

    mock_http = httpx.Client(transport=httpx.MockTransport(web_handler))
    sres = tools.search_web(session, settings, "python docs", http=mock_http)
    assert sres["results"][0]["title"] == "Python Docs"
    page = tools.read_webpage(session, settings, "https://docs.python.org/3/", http=mock_http)
    assert page["title"] == "Python Docs" and "Read the manual." in page["content"]


def test_search_transactions_and_create_goal(doc_env, session):
    _, _, settings = doc_env
    dana = session.scalar(select(Wallet.id).where(Wallet.name == "DANA"))
    session.add(Transaction(
        wallet_id=dana,
        direction="out",
        amount_idr=45_000,
        counterparty="Kopi Kenangan",
        kind="spending",
        occurred_at=datetime.now(timezone.utc),
        note="Ngopi tugas",
        source="manual",
    ))
    session.commit()

    found = tools.search_transactions(session, settings, query="kenangan")
    assert len(found) == 1 and found[0]["amount_idr"] == 45_000

    g = tools.create_goal(session, settings, name="Beli SSD", target_idr=1_500_000, goal_type="saving", deadline="2027-01-31")
    session.commit()
    assert g["status"] == "ok" and session.get(Goal, g["goal_id"]) is not None
