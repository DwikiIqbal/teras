"""Document text extraction, PDF merging, and PDF generation helpers."""
import base64
import io
import logging
import re
import xml.etree.ElementTree as ET
import zipfile
from html.parser import HTMLParser
from pathlib import Path

import httpx
from fpdf import FPDF
from pypdf import PdfReader, PdfWriter

from app.config import Settings

log = logging.getLogger(__name__)

MAX_EXTRACTED_CHARS = 40_000
IMAGE_EXTS = {".jpg", ".jpeg", ".png", ".webp", ".gif", ".bmp"}
TEXT_EXTS = {
    ".txt", ".md", ".markdown", ".csv", ".json", ".py", ".kt", ".java",
    ".js", ".ts", ".tsx", ".jsx", ".c", ".cpp", ".h", ".hpp", ".sql",
    ".xml", ".yaml", ".yml", ".toml", ".ini", ".sh", ".log", ".css",
}


class _HTMLTextParser(HTMLParser):
    _BLOCK_TAGS = {"p", "br", "li", "div", "tr", "h1", "h2", "h3", "h4", "h5", "h6", "blockquote", "pre", "hr"}

    def __init__(self) -> None:
        super().__init__(convert_charrefs=True)
        self._skip = 0
        self._parts: list[str] = []

    def handle_starttag(self, tag: str, attrs) -> None:
        t = tag.lower()
        if t in ("script", "style", "noscript"):
            self._skip += 1
        elif t in self._BLOCK_TAGS and self._skip == 0:
            self._parts.append("\n")
            if t == "li":
                self._parts.append("- ")

    def handle_endtag(self, tag: str) -> None:
        t = tag.lower()
        if t in ("script", "style", "noscript"):
            self._skip = max(0, self._skip - 1)
        elif t in self._BLOCK_TAGS and self._skip == 0:
            self._parts.append("\n")

    def handle_data(self, data: str) -> None:
        if self._skip == 0:
            self._parts.append(data)

    def text(self) -> str:
        raw = "".join(self._parts)
        lines = [re.sub(r"[ \t\r]+", " ", ln).strip() for ln in raw.splitlines()]
        out: list[str] = []
        blank = 0
        for ln in lines:
            if not ln:
                blank += 1
                if blank <= 1 and out:
                    out.append("")
            else:
                blank = 0
                out.append(ln)
        return "\n".join(out).strip()


def strip_html(raw: str | None) -> str:
    if not raw:
        return ""
    parser = _HTMLTextParser()
    parser.feed(raw)
    parser.close()
    return parser.text()


def _truncate(text: str, limit: int = MAX_EXTRACTED_CHARS) -> str:
    if len(text) <= limit:
        return text
    return text[:limit] + "\n...[dipotong]"


def extract_pdf_text(data: bytes, page_start: int = 1, page_end: int | None = None) -> tuple[str, int]:
    """Return (extracted_text, total_pages) from PDF bytes for 1-based [page_start..page_end]."""
    try:
        reader = PdfReader(io.BytesIO(data))
    except Exception as exc:
        raise ValueError("PDF tidak valid") from exc
    total = len(reader.pages)
    if total == 0:
        return "", 0
    start = max(1, page_start)
    end = min(total, page_end if page_end is not None else total)
    chunks: list[str] = []
    for idx in range(start - 1, end):
        try:
            page_txt = (reader.pages[idx].extract_text() or "").strip()
        except Exception:
            page_txt = ""
        header = f"--- Halaman {idx + 1}/{total} ---"
        chunks.append(f"{header}\n{page_txt}" if page_txt else f"{header}\n(tidak ada teks terbaca)")
    return _truncate("\n\n".join(chunks)), total


def extract_docx_text(data: bytes) -> str:
    """Extract paragraph text from a .docx zip archive."""
    try:
        with zipfile.ZipFile(io.BytesIO(data)) as zf:
            xml_bytes = zf.read("word/document.xml")
    except Exception as exc:
        raise ValueError("File DOCX tidak valid") from exc
    root = ET.fromstring(xml_bytes)
    paragraphs: list[str] = []
    for p in root.iter():
        if p.tag.endswith("}p") or p.tag == "p":
            runs = [node.text for node in p.iter() if (node.tag.endswith("}t") or node.tag == "t") and node.text]
            if runs:
                paragraphs.append("".join(runs))
    return _truncate("\n".join(paragraphs).strip())


def extract_pptx_text(data: bytes) -> str:
    """Extract slide text in slide order from a .pptx zip archive."""
    try:
        with zipfile.ZipFile(io.BytesIO(data)) as zf:
            slide_names = [
                n for n in zf.namelist()
                if re.fullmatch(r"ppt/slides/slide\d+\.xml", n)
            ]
            slide_names.sort(key=lambda n: int(re.search(r"slide(\d+)\.xml$", n).group(1)))
            slides_out: list[str] = []
            for idx, name in enumerate(slide_names, start=1):
                root = ET.fromstring(zf.read(name))
                texts = [
                    node.text.strip()
                    for node in root.iter()
                    if (node.tag.endswith("}t") or node.tag == "t") and node.text and node.text.strip()
                ]
                body = "\n".join(texts)
                slides_out.append(f"--- Slide {idx} ---\n{body}" if body else f"--- Slide {idx} ---\n(kosong)")
    except Exception as exc:
        raise ValueError("File PPTX tidak valid") from exc
    return _truncate("\n\n".join(slides_out).strip())


def extract_image_text(
    filename: str,
    content_type: str,
    data: bytes,
    settings: Settings | None,
    http: httpx.Client | None = None,
) -> str:
    """Describe or OCR an uploaded image via 9Router vision models when available, with safe fallback."""
    fallback = f"[Gambar: {filename} ({len(data)} byte) — teks tidak dapat diekstrak otomatis]"
    if settings is None or not settings.llm_base_url or not data:
        return fallback

    mime = content_type if content_type.startswith("image/") else "image/jpeg"
    b64 = base64.b64encode(data).decode("ascii")
    data_url = f"data:{mime};base64,{b64}"

    configured = [m.strip() for m in settings.llm_models.split(",") if m.strip()]
    candidates: list[str] = []
    for m in ["oc/nemotron-3.5-super-vl-free", *configured]:
        if m not in candidates:
            candidates.append(m)

    url = settings.llm_base_url.rstrip("/") + "/chat/completions"
    headers = {"Content-Type": "application/json"}
    if settings.llm_api_key:
        headers["Authorization"] = f"Bearer {settings.llm_api_key}"

    client = http or httpx.Client(timeout=30.0)
    owns = http is None
    try:
        for model in candidates[:2]:
            payload = {
                "model": model,
                "messages": [
                    {
                        "role": "user",
                        "content": [
                            {
                                "type": "text",
                                "text": (
                                    "Transkripsikan semua teks penting, rumus, soal, atau isi gambar ini "
                                    "dalam bahasa Indonesia yang jelas. Jika tidak ada teks, jelaskan isi gambarnya."
                                ),
                            },
                            {"type": "image_url", "image_url": {"url": data_url}},
                        ],
                    }
                ],
                "max_tokens": 1200,
            }
            try:
                resp = client.post(url, json=payload, headers=headers, timeout=30.0)
            except (httpx.TransportError, httpx.TimeoutException):
                continue
            if 200 <= resp.status_code < 300:
                try:
                    content = resp.json()["choices"][0]["message"]["content"]
                except (ValueError, KeyError, IndexError, TypeError):
                    content = None
                if isinstance(content, str) and content.strip():
                    return _truncate(content.strip())
    finally:
        if owns:
            client.close()

    return fallback


def extract_text(
    filename: str,
    content_type: str,
    data: bytes,
    *,
    settings: Settings | None = None,
    http: httpx.Client | None = None,
) -> str:
    """Extract readable plain text from PDF, DOCX, PPTX, HTML, plain text/code, or image bytes."""
    ext = Path(filename or "").suffix.lower()
    ctype = (content_type or "").lower()

    if ext == ".pdf" or "pdf" in ctype or data.startswith(b"%PDF"):
        txt, _ = extract_pdf_text(data)
        return txt
    if ext == ".docx" or "wordprocessingml" in ctype:
        return extract_docx_text(data)
    if ext == ".pptx" or "presentationml" in ctype:
        return extract_pptx_text(data)
    if ext in (".html", ".htm") or "text/html" in ctype:
        return _truncate(strip_html(data.decode("utf-8", errors="replace")))
    if ext in IMAGE_EXTS or ctype.startswith("image/"):
        return extract_image_text(filename or "gambar", ctype or "image/jpeg", data, settings, http=http)
    if ext in TEXT_EXTS or ctype.startswith("text/") or "json" in ctype or "xml" in ctype:
        return _truncate(data.decode("utf-8", errors="replace").strip())

    # Heuristic plain-text check if content is mostly printable UTF-8
    sample = data[:4096]
    if sample and b"\x00" not in sample:
        decoded = data.decode("utf-8", errors="replace").strip()
        return _truncate(decoded)
    return f"[File biner: {filename} ({len(data)} byte) — format tidak mendukung ekstraksi teks]"


def merge_pdfs(existing: bytes, incoming: bytes) -> tuple[bytes, int]:
    """Append pages of incoming PDF after existing PDF and return (merged_bytes, total_pages)."""
    try:
        r1 = PdfReader(io.BytesIO(existing))
        r2 = PdfReader(io.BytesIO(incoming))
    except Exception as exc:
        raise ValueError("PDF tidak valid") from exc

    writer = PdfWriter()
    for page in r1.pages:
        writer.add_page(page)
    for page in r2.pages:
        writer.add_page(page)

    buf = io.BytesIO()
    writer.write(buf)
    return buf.getvalue(), len(writer.pages)


_UNICODE_MAP = str.maketrans({
    "\u2018": "'",
    "\u2019": "'",
    "\u201c": '"',
    "\u201d": '"',
    "\u2013": "-",
    "\u2014": "--",
    "\u2212": "-",
    "\u2022": "-",
    "\u2026": "...",
    "\u00a0": " ",
    "\t": "    ",
})


def _sanitize_pdf_text(text: str) -> str:
    cleaned = text.translate(_UNICODE_MAP)
    return cleaned.encode("latin-1", errors="replace").decode("latin-1")


def render_markdown_pdf(title: str, content: str) -> tuple[bytes, int]:
    """Render clean A4 PDF bytes and return (pdf_bytes, page_count)."""
    pdf = FPDF(format="A4")
    pdf.set_margins(18, 18, 18)
    pdf.set_auto_page_break(auto=True, margin=18)
    pdf.add_page()
    width = pdf.epw

    safe_title = _sanitize_pdf_text(title.strip() or "Dokumen Hermes")
    pdf.set_font("Helvetica", style="B", size=15)
    pdf.set_x(pdf.l_margin)
    pdf.multi_cell(width, 8, safe_title, new_x="LMARGIN", new_y="NEXT")
    pdf.ln(3)

    body = _sanitize_pdf_text(content.strip())
    for raw_line in body.splitlines():
        line = raw_line.rstrip()
        if not line:
            pdf.ln(3)
            continue
        pdf.set_x(pdf.l_margin)
        if line.startswith(("# ", "## ", "### ")):
            heading = line.lstrip("#").strip()
            pdf.ln(2)
            pdf.set_font("Helvetica", style="B", size=12)
            pdf.multi_cell(width, 6.5, heading, new_x="LMARGIN", new_y="NEXT")
        else:
            pdf.set_font("Helvetica", size=10.5)
            pdf.multi_cell(width, 5.8, line, new_x="LMARGIN", new_y="NEXT")

    out = bytes(pdf.output())
    return out, pdf.page_no()
