"""Vision-based receipt parsing via 9Router (OpenAI-compatible) with Gemini fallback (spec §5.1)."""
import base64
import datetime as dt
import json
import logging
import re
from typing import Literal
from zoneinfo import ZoneInfo

import httpx
from pydantic import BaseModel

from app.config import Settings
from app.models import CATEGORIES, INCOME_CATEGORIES, WALLETS

log = logging.getLogger(__name__)

MAX_RECEIPT_BYTES = 5 * 1024 * 1024
ALLOWED_IMAGE_TYPES = frozenset({"image/jpeg", "image/jpg", "image/png", "image/webp"})
VISION_TIMEOUT_S = 15.0
GEMINI_ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent"
GEMINI_MODEL = "gemini-2.5-flash"

_WALLET_BY_LOWER = {name.lower(): name for name, _ in WALLETS}
_SPENDING_CATEGORY_BY_LOWER = {name.lower(): name for name, _, _ in CATEGORIES}
_INCOME_CATEGORY_BY_LOWER = {name.lower(): name for name, _, _ in INCOME_CATEGORIES}
_FENCE_RE = re.compile(r"^```(?:json)?\s*|\s*```$", re.IGNORECASE)
_TRAILING_ZERO_DEC_RE = re.compile(r"[.,]00$")


class ReceiptParseOut(BaseModel):
    is_receipt: bool
    confidence: Literal["high", "medium", "low"] = "low"
    wallet: str | None = None
    direction: Literal["out", "in"] = "out"
    kind: Literal["spending", "income", "transfer"] = "spending"
    target_wallet: str | None = None
    amount_idr: int | None = None
    counterparty: str | None = None
    occurred_at: dt.datetime | None = None
    suggested_category: str | None = None


def _not_a_receipt() -> ReceiptParseOut:
    return ReceiptParseOut(is_receipt=False, confidence="low")


def _build_prompt() -> str:
    wallets = ", ".join(name for name, _ in WALLETS)
    spend_cats = ", ".join(name for name, _, _ in CATEGORIES)
    inc_cats = ", ".join(name for name, _, _ in INCOME_CATEGORIES)
    return (
        "Analisis gambar ini dan kembalikan HANYA satu objek JSON valid tanpa markdown atau teks lain.\n"
        "Jika gambar BUKAN bukti pembayaran/struk/mutasi/transfer (misal chat, meme, wallpaper, foto biasa), "
        'kembalikan {"is_receipt": false, "confidence": "high"}.\n'
        "Jika ini bukti transaksi, kembalikan JSON dengan field persis:\n"
        "{\n"
        '  "is_receipt": true,\n'
        '  "confidence": "high" | "medium" | "low",\n'
        f'  "wallet": salah satu dari [{wallets}] atau null,\n'
        '  "direction": "out" | "in",\n'
        '  "kind": "spending" | "income" | "transfer",\n'
        f'  "target_wallet": salah satu dari [{wallets}] jika transfer antar dompet sendiri, else null,\n'
        '  "amount_idr": integer rupiah positif (tanpa titik/koma) atau null,\n'
        '  "counterparty": nama merchant / penerima / pengirim atau null,\n'
        '  "occurred_at": ISO-8601 datetime dengan zona waktu (mis. 2026-12-14T10:15:00+07:00) atau null,\n'
        f'  "suggested_category": salah satu dari [{spend_cats}] (pengeluaran) atau [{inc_cats}] (pemasukan) atau null\n'
        "}"
    )


def _extract_json(text: str) -> dict | None:
    cleaned = _FENCE_RE.sub("", (text or "").strip()).strip()
    if not cleaned:
        return None
    try:
        parsed = json.loads(cleaned)
    except ValueError:
        start, end = cleaned.find("{"), cleaned.rfind("}")
        if start == -1 or end <= start:
            return None
        try:
            parsed = json.loads(cleaned[start : end + 1])
        except ValueError:
            return None
    return parsed if isinstance(parsed, dict) else None


def _coerce_wallet(value: object) -> str | None:
    if not isinstance(value, str):
        return None
    return _WALLET_BY_LOWER.get(value.strip().lower())


def _coerce_amount(value: object) -> int | None:
    if isinstance(value, bool) or value is None:
        return None
    if isinstance(value, int):
        return value if value > 0 else None
    if isinstance(value, float):
        ival = int(round(value))
        return ival if ival > 0 else None
    if isinstance(value, str):
        cleaned = _TRAILING_ZERO_DEC_RE.sub("", value.strip())
        digits = re.sub(r"[^\d]", "", cleaned)
        if not digits:
            return None
        ival = int(digits)
        return ival if ival > 0 else None
    return None


def _coerce_datetime(value: object, tz_name: str) -> dt.datetime | None:
    if not isinstance(value, str) or not value.strip():
        return None
    raw = value.strip()
    if raw.endswith("Z"):
        raw = raw[:-1] + "+00:00"
    try:
        parsed = dt.datetime.fromisoformat(raw)
    except ValueError:
        return None
    if parsed.tzinfo is None:
        parsed = parsed.replace(tzinfo=ZoneInfo(tz_name))
    return parsed.astimezone(dt.timezone.utc)


def _coerce_output(data: dict, tz_name: str) -> ReceiptParseOut:
    confidence = data.get("confidence")
    if confidence not in ("high", "medium", "low"):
        confidence = "low"

    raw_is_receipt = data.get("is_receipt")
    is_receipt = raw_is_receipt is True or (
        isinstance(raw_is_receipt, str) and raw_is_receipt.strip().lower() == "true"
    )
    if not is_receipt:
        return ReceiptParseOut(is_receipt=False, confidence=confidence)

    direction = data.get("direction")
    if direction not in ("out", "in"):
        direction = "out"

    kind = data.get("kind")
    if kind not in ("spending", "income", "transfer"):
        kind = "spending" if direction == "out" else "income"

    wallet = _coerce_wallet(data.get("wallet"))
    target_wallet = _coerce_wallet(data.get("target_wallet"))
    if target_wallet is not None and target_wallet == wallet:
        target_wallet = None

    amount_idr = _coerce_amount(data.get("amount_idr"))

    cp_raw = data.get("counterparty")
    counterparty = cp_raw.strip()[:200] if isinstance(cp_raw, str) and cp_raw.strip() else None

    occurred_at = _coerce_datetime(data.get("occurred_at"), tz_name)

    cat_raw = data.get("suggested_category")
    suggested_category: str | None = None
    if isinstance(cat_raw, str) and cat_raw.strip():
        key = cat_raw.strip().lower()
        if kind == "spending":
            suggested_category = _SPENDING_CATEGORY_BY_LOWER.get(key)
        elif kind == "income":
            suggested_category = _INCOME_CATEGORY_BY_LOWER.get(key)

    return ReceiptParseOut(
        is_receipt=True,
        confidence=confidence,
        wallet=wallet,
        direction=direction,
        kind=kind,
        target_wallet=target_wallet,
        amount_idr=amount_idr,
        counterparty=counterparty,
        occurred_at=occurred_at,
        suggested_category=suggested_category,
    )


def _extract_openai_content(resp: httpx.Response) -> str | None:
    """Extract assistant text from either a standard JSON completion or an SSE chunk stream (9Router `daily`)."""
    raw = resp.text or ""
    stripped = raw.lstrip()
    if stripped.startswith("data:"):
        parts: list[str] = []
        for line in raw.splitlines():
            line = line.strip()
            if not line.startswith("data:"):
                continue
            payload = line[5:].strip()
            if not payload or payload == "[DONE]":
                continue
            try:
                chunk = json.loads(payload)
                choice = chunk["choices"][0]
                delta = choice.get("delta") or choice.get("message") or {}
                piece = delta.get("content")
                if isinstance(piece, str):
                    parts.append(piece)
            except (ValueError, KeyError, IndexError, TypeError):
                continue
        return "".join(parts) if parts else None
    try:
        content = resp.json()["choices"][0]["message"]["content"]
        return content if isinstance(content, str) else None
    except (ValueError, KeyError, IndexError, TypeError):
        return None


def _call_openai_vision(
    client: httpx.Client, settings: Settings, mime: str, b64: str, prompt: str
) -> dict | None:
    models = [m.strip() for m in settings.llm_models.split(",") if m.strip()]
    base_url = (settings.llm_base_url or "").rstrip("/")
    if not base_url or not models:
        return None
    url = f"{base_url}/chat/completions"
    headers = {"Content-Type": "application/json"}
    if settings.llm_api_key:
        headers["Authorization"] = f"Bearer {settings.llm_api_key}"

    data_uri = f"data:{mime};base64,{b64}"
    for model in models:
        payload = {
            "model": model,
            "stream": False,
            "temperature": 0,
            "messages": [
                {
                    "role": "user",
                    "content": [
                        {"type": "text", "text": prompt},
                        {"type": "image_url", "image_url": {"url": data_uri}},
                    ],
                }
            ],
        }
        try:
            resp = client.post(url, json=payload, headers=headers, timeout=VISION_TIMEOUT_S)
        except httpx.HTTPError as exc:
            log.warning("receipt vision: %s transport error (%s)", model, type(exc).__name__)
            continue
        if resp.status_code != 200:
            log.warning("receipt vision: %s http %s", model, resp.status_code)
            continue
        content = _extract_openai_content(resp)
        if not content:
            log.warning("receipt vision: %s malformed response", model)
            continue
        parsed = _extract_json(content)
        if parsed is not None:
            return parsed
    return None


def _call_gemini_vision(
    client: httpx.Client, settings: Settings, mime: str, b64: str, prompt: str
) -> dict | None:
    if not settings.gemini_api_key:
        return None
    url = GEMINI_ENDPOINT.format(model=GEMINI_MODEL)
    payload = {
        "contents": [
            {
                "parts": [
                    {"text": prompt},
                    {"inline_data": {"mime_type": mime, "data": b64}},
                ]
            }
        ],
        "generationConfig": {"temperature": 0, "responseMimeType": "application/json"},
    }
    try:
        resp = client.post(
            url,
            headers={"x-goog-api-key": settings.gemini_api_key},
            json=payload,
            timeout=VISION_TIMEOUT_S,
        )
        if resp.status_code != 200:
            log.warning("receipt vision gemini http %s", resp.status_code)
            return None
        text = resp.json()["candidates"][0]["content"]["parts"][0]["text"]
    except (httpx.HTTPError, ValueError, KeyError, IndexError, TypeError):
        log.warning("receipt vision gemini call failed")
        return None
    return _extract_json(text if isinstance(text, str) else "")


def parse_receipt_image(
    image_bytes: bytes,
    content_type: str,
    settings: Settings,
    http: httpx.Client | None = None,
) -> ReceiptParseOut:
    if not image_bytes:
        return _not_a_receipt()
    mime = (content_type or "").split(";")[0].strip().lower()
    if mime == "image/jpg":
        mime = "image/jpeg"
    if mime not in ALLOWED_IMAGE_TYPES:
        return _not_a_receipt()

    b64 = base64.b64encode(image_bytes).decode("ascii")
    prompt = _build_prompt()

    client = http or httpx.Client(follow_redirects=False, timeout=VISION_TIMEOUT_S)
    owns_client = http is None
    try:
        data = _call_openai_vision(client, settings, mime, b64, prompt)
        if data is None:
            data = _call_gemini_vision(client, settings, mime, b64, prompt)
        if data is None:
            return _not_a_receipt()
        return _coerce_output(data, settings.timezone)
    finally:
        if owns_client:
            client.close()
