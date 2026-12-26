import json
import logging

import httpx

log = logging.getLogger(__name__)

ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent"
TIMEOUT = 8.0


class LlmCategorizer:
    """Asks Gemini for one category. Sends only the normalized merchant name and the amount (spec §12)."""

    def __init__(self, api_key: str, client: httpx.Client, model: str = "gemini-2.5-flash"):
        self._key = api_key
        self._client = client
        self._model = model

    def suggest(self, counterparty_norm: str, amount_idr: int, categories: list[str],
                note: str | None = None, kind: str = "spending") -> str | None:
        what = "pemasukan" if kind == "income" else "pengeluaran"
        prompt = (
            f"Kategorikan transaksi {what} ini. Jawab HANYA dengan satu nama kategori dari daftar, "
            f"tanpa kata lain.\nDaftar: {', '.join(categories)}\n"
            f"Merchant: {counterparty_norm}\nNominal: {amount_idr} rupiah"
        )
        if note and note.strip():
            # The owner's own words about this one payment (Direct Reply); spec §6.
            prompt += f"\nCatatan: {note.strip()[:200]}"
        try:
            r = self._client.post(
                ENDPOINT.format(model=self._model),
                # Key in a header, not the URL, so it never shows up in request logs.
                headers={"x-goog-api-key": self._key},
                json={"contents": [{"parts": [{"text": prompt}]}], "generationConfig": {"temperature": 0}},
                timeout=TIMEOUT,
            )
            if r.status_code != 200:
                log.info("gemini http %s", r.status_code)
                return None
            text = r.json()["candidates"][0]["content"]["parts"][0]["text"]
        except (httpx.HTTPError, ValueError, KeyError, IndexError, TypeError):
            log.info("gemini call failed")
            return None
        answer = (text or "").strip().strip(".").strip()
        by_lower = {c.lower(): c for c in categories}
        return by_lower.get(answer.lower())


    def name_category(self, phrase: str, kind: str, existing: list[str]) -> str | None:
        """One short category name (max 3 words) for a note the owner keeps repeating; an existing name when one fits."""
        what = "pemasukan" if kind == "income" else "pengeluaran"
        prompt = (
            f"Pemilik sering mencatat {what} dengan catatan yang sama. Beri SATU nama kategori pendek "
            f"(maksimal 3 kata, huruf judul). Kalau salah satu kategori yang sudah ada cocok, jawab persis "
            f"dengan nama itu. Jawab HANYA nama kategori, tanpa kata lain.\n"
            f"Kategori yang sudah ada: {', '.join(existing)}\nCatatan: {phrase[:120]}"
        )
        try:
            r = self._client.post(
                ENDPOINT.format(model=self._model),
                headers={"x-goog-api-key": self._key},
                json={"contents": [{"parts": [{"text": prompt}]}], "generationConfig": {"temperature": 0}},
                timeout=TIMEOUT,
            )
            if r.status_code != 200:
                log.info("gemini http %s", r.status_code)
                return None
            text = r.json()["candidates"][0]["content"]["parts"][0]["text"]
        except (httpx.HTTPError, ValueError, KeyError, IndexError, TypeError):
            log.info("gemini call failed")
            return None
        lines = (text or "").strip().splitlines()
        words = lines[0].strip().strip(".").split() if lines else []
        if not words or len(words) > 3:
            return None
        return " ".join(w[:1].upper() + w[1:] for w in words)[:64]


    def classify_notification(self, app: str, title: str, text: str) -> dict | None:
        """Sort one notification nobody could parse: payment, info, or unsure. None on any failure or bad shape."""
        prompt = (
            "Kamu memilah notifikasi HP milik satu orang. Tentukan jenis notifikasi ini:\n"
            "- \"transaksi\": uang benar-benar sudah keluar atau masuk (transfer, pembayaran, top up, saldo masuk).\n"
            "- \"info\": bukan transaksi, misalnya event, promo, pengumuman, kode OTP, atau info biasa.\n"
            "- \"ragu\": tidak yakin.\n"
            "Jawab HANYA JSON dengan kunci: jenis (\"transaksi\"|\"info\"|\"ragu\"), arah (\"in\"|\"out\"|null), "
            "nominal (angka rupiah bulat atau null), lawan (nama penerima/pengirim atau null).\n"
            f"Aplikasi: {app}\nJudul: {title[:200]}\nIsi: {text[:1000]}"
        )
        try:
            r = self._client.post(
                ENDPOINT.format(model=self._model),
                headers={"x-goog-api-key": self._key},
                json={"contents": [{"parts": [{"text": prompt}]}],
                      "generationConfig": {"temperature": 0, "responseMimeType": "application/json"}},
                timeout=TIMEOUT,
            )
            if r.status_code != 200:
                log.info("gemini http %s", r.status_code)
                return None
            data = json.loads(r.json()["candidates"][0]["content"]["parts"][0]["text"])
        except (httpx.HTTPError, ValueError, KeyError, IndexError, TypeError):
            log.info("gemini call failed")
            return None
        if not isinstance(data, dict):
            return None
        jenis, arah, nominal, lawan = data.get("jenis"), data.get("arah"), data.get("nominal"), data.get("lawan")
        if jenis not in ("transaksi", "info", "ragu") or arah not in ("in", "out", None):
            return None
        if isinstance(nominal, str) and nominal.isascii() and nominal.isdigit():
            nominal = int(nominal)
        elif isinstance(nominal, float) and nominal.is_integer():
            nominal = int(nominal)
        if nominal is not None and (isinstance(nominal, bool) or not isinstance(nominal, int) or nominal <= 0):
            return None
        if lawan is not None and not isinstance(lawan, str):
            return None
        return {"jenis": jenis, "arah": arah, "nominal": nominal, "lawan": (lawan or "").strip()[:255] or None}
