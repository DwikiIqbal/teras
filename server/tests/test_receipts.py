import datetime as dt
import json

import httpx
from sqlalchemy import func, select

from app.config import Settings
from app.models import Transaction, Wallet
from app.receipts import parse_receipt_image

FAKE_JPEG = b"\xff\xd8\xff\xe0" + b"\x00" * 64


def _mock_openai_client(payload: dict, status_code: int = 200) -> httpx.Client:
    def _handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(
            status_code,
            json={"choices": [{"message": {"content": json.dumps(payload)}}]},
        )

    return httpx.Client(transport=httpx.MockTransport(_handler))


def test_parse_receipt_valid_shopeepay_qris(client, auth, session):
    client.app.state.receipt_http = _mock_openai_client(
        {
            "is_receipt": True,
            "confidence": "high",
            "wallet": "ShopeePay",
            "direction": "out",
            "kind": "spending",
            "target_wallet": None,
            "amount_idr": 18000,
            "counterparty": "Kopi Kenangan",
            "occurred_at": "2026-12-14T10:15:00+07:00",
            "suggested_category": "Makan",
        }
    )

    r = client.post(
        "/v1/receipts/parse",
        headers=auth,
        files={"image": ("struk.jpg", FAKE_JPEG, "image/jpeg")},
    )
    assert r.status_code == 200
    body = r.json()
    assert body["is_receipt"] is True
    assert body["confidence"] == "high"
    assert body["wallet"] == "ShopeePay"
    assert body["direction"] == "out"
    assert body["kind"] == "spending"
    assert body["target_wallet"] is None
    assert body["amount_idr"] == 18000
    assert body["counterparty"] == "Kopi Kenangan"
    assert body["suggested_category"] == "Makan"
    assert body["occurred_at"] is not None

    # /v1/receipts/parse MUST NEVER insert into transaction
    count = session.scalar(select(func.count()).select_from(Transaction))
    assert count == 0


def test_parse_receipt_non_receipt_returns_false(client, auth, session):
    client.app.state.receipt_http = _mock_openai_client(
        {
            "is_receipt": False,
            "confidence": "high",
        }
    )

    r = client.post(
        "/v1/receipts/parse",
        headers=auth,
        files={"image": ("meme.png", b"\x89PNG\r\n\x1a\n" + b"\x00" * 32, "image/png")},
    )
    assert r.status_code == 200
    body = r.json()
    assert body["is_receipt"] is False
    assert body["amount_idr"] is None
    assert session.scalar(select(func.count()).select_from(Transaction)) == 0


def test_parse_receipt_rejects_oversize_or_non_image(client, auth):
    oversize = b"\xff\xd8\xff\xe0" + b"a" * (5 * 1024 * 1024 + 1)
    r_big = client.post(
        "/v1/receipts/parse",
        headers=auth,
        files={"image": ("huge.jpg", oversize, "image/jpeg")},
    )
    assert r_big.status_code == 413

    r_pdf = client.post(
        "/v1/receipts/parse",
        headers=auth,
        files={"image": ("doc.pdf", b"%PDF-1.4\n...", "application/pdf")},
    )
    assert r_pdf.status_code == 422

    r_txt = client.post(
        "/v1/receipts/parse",
        headers=auth,
        files={"image": ("note.txt", b"hello", "text/plain")},
    )
    assert r_txt.status_code == 422


def test_parse_receipt_image_gemini_fallback_and_wallet_validation():
    calls: list[str] = []

    def _handler(request: httpx.Request) -> httpx.Response:
        calls.append(str(request.url))
        if "generativelanguage.googleapis.com" in str(request.url):
            return httpx.Response(
                200,
                json={
                    "candidates": [
                        {
                            "content": {
                                "parts": [
                                    {
                                        "text": json.dumps(
                                            {
                                                "is_receipt": True,
                                                "confidence": "medium",
                                                "wallet": "shopeepay",
                                                "direction": "out",
                                                "kind": "spending",
                                                "target_wallet": "UnknownBank",
                                                "amount_idr": 25000,
                                                "counterparty": "Warung Bakso",
                                            }
                                        )
                                    }
                                ]
                            }
                        }
                    ]
                },
            )
        return httpx.Response(503, text="upstream down")

    settings = Settings(
        api_token="test-token",
        llm_base_url="http://9router.local/v1",
        llm_models="m1",
        gemini_api_key="gem-key",
    )
    with httpx.Client(transport=httpx.MockTransport(_handler)) as http:
        out = parse_receipt_image(FAKE_JPEG, "image/jpeg", settings, http=http)

    assert out.is_receipt is True
    assert out.wallet == "ShopeePay"
    assert out.target_wallet is None
    assert out.amount_idr == 25000
    assert any("generativelanguage.googleapis.com" in u for u in calls)


def test_save_receipt_creates_tx_and_deduplicates_3min(client, auth, session):
    t0 = dt.datetime(2026, 12, 14, 10, 0, 0, tzinfo=dt.timezone.utc)

    # 1. First save creates a source="receipt" transaction
    r1 = client.post(
        "/v1/entries/receipt",
        headers=auth,
        json={
            "wallet": "ShopeePay",
            "direction": "out",
            "kind": "spending",
            "amount_idr": 18000,
            "counterparty": "Kopi Kenangan",
            "category": "Makan",
            "occurred_at": t0.isoformat(),
            "note": "Es kopi susu",
        },
    )
    assert r1.status_code == 200
    d1 = r1.json()
    assert d1["deduplicated"] is False
    tx1_id = d1["id"]

    tx1 = session.get(Transaction, tx1_id)
    assert tx1 is not None
    assert tx1.source == "receipt"
    assert tx1.amount_idr == 18000
    assert tx1.counterparty == "Kopi Kenangan"

    # 2. Second receipt within 3 minutes deduplicates against the first receipt
    r2 = client.post(
        "/v1/entries/receipt",
        headers=auth,
        json={
            "wallet": "ShopeePay",
            "direction": "out",
            "kind": "spending",
            "amount_idr": 18000,
            "counterparty": "Kopi Kenangan",
            "occurred_at": (t0 + dt.timedelta(minutes=2)).isoformat(),
        },
    )
    assert r2.status_code == 200
    assert r2.json() == {"id": tx1_id, "deduplicated": True}

    # 3. Existing notification tx within 3 minutes deduplicates and enriches empty note/counterparty
    dana_id = session.scalar(select(Wallet.id).where(Wallet.name == "DANA"))
    notif_tx = Transaction(
        wallet_id=dana_id,
        direction="out",
        amount_idr=32000,
        counterparty=None,
        kind="spending",
        occurred_at=t0,
        source="notification",
        note=None,
    )
    session.add(notif_tx)
    session.commit()

    r3 = client.post(
        "/v1/entries/receipt",
        headers=auth,
        json={
            "wallet": "DANA",
            "direction": "out",
            "kind": "spending",
            "amount_idr": 32000,
            "counterparty": "Indomaret",
            "note": "Air mineral",
            "occurred_at": (t0 + dt.timedelta(seconds=90)).isoformat(),
        },
    )
    assert r3.status_code == 200
    assert r3.json() == {"id": notif_tx.id, "deduplicated": True}
    session.expire_all()
    refreshed_notif = session.get(Transaction, notif_tx.id)
    assert refreshed_notif.counterparty == "Indomaret"
    assert refreshed_notif.note == "Air mineral"

    # 4. Existing gmail tx within 3 minutes also deduplicates
    brimo_id = session.scalar(select(Wallet.id).where(Wallet.name == "BRImo"))
    gmail_tx = Transaction(
        wallet_id=brimo_id,
        direction="out",
        amount_idr=75000,
        counterparty="Tokopedia",
        kind="spending",
        occurred_at=t0,
        source="gmail",
        note=None,
    )
    session.add(gmail_tx)
    session.commit()

    r4 = client.post(
        "/v1/entries/receipt",
        headers=auth,
        json={
            "wallet": "BRImo",
            "direction": "out",
            "kind": "spending",
            "amount_idr": 75000,
            "counterparty": "Tokopedia",
            "note": "Buku kuliah",
            "occurred_at": (t0 - dt.timedelta(minutes=2)).isoformat(),
        },
    )
    assert r4.status_code == 200
    assert r4.json() == {"id": gmail_tx.id, "deduplicated": True}
    session.expire_all()
    assert session.get(Transaction, gmail_tx.id).note == "Buku kuliah"


def test_save_receipt_transfer_pairs_or_creates_leg(client, auth, session):
    t0 = dt.datetime(2026, 12, 14, 11, 0, 0, tzinfo=dt.timezone.utc)

    # Case A: no existing receiving leg -> creates synthetic incoming leg on BRImo
    r1 = client.post(
        "/v1/entries/receipt",
        headers=auth,
        json={
            "wallet": "ShopeePay",
            "direction": "out",
            "kind": "transfer",
            "target_wallet": "BRImo",
            "amount_idr": 100000,
            "counterparty": "Transfer ke BRImo",
            "occurred_at": t0.isoformat(),
        },
    )
    assert r1.status_code == 200
    d1 = r1.json()
    assert d1["deduplicated"] is False

    session.expire_all()
    out_tx = session.get(Transaction, d1["id"])
    assert out_tx is not None
    assert out_tx.kind == "transfer"
    assert out_tx.transfer_pair_id is not None

    brimo_id = session.scalar(select(Wallet.id).where(Wallet.name == "BRImo"))
    leg = session.get(Transaction, out_tx.transfer_pair_id)
    assert leg is not None
    assert leg.wallet_id == brimo_id
    assert leg.direction == "in"
    assert leg.kind == "transfer"
    assert leg.amount_idr == 100000
    assert leg.transfer_pair_id == out_tx.id

    # Case B: existing incoming leg on BRImo within PAIR_WINDOW -> pairs with it instead of creating a new one
    t1 = t0 + dt.timedelta(hours=2)
    existing_in = Transaction(
        wallet_id=brimo_id,
        direction="in",
        amount_idr=50000,
        counterparty="ShopeePay",
        kind="income",
        occurred_at=t1 + dt.timedelta(minutes=1),
        source="notification",
    )
    session.add(existing_in)
    session.commit()

    r2 = client.post(
        "/v1/entries/receipt",
        headers=auth,
        json={
            "wallet": "ShopeePay",
            "direction": "out",
            "kind": "transfer",
            "target_wallet": "BRImo",
            "amount_idr": 50000,
            "occurred_at": t1.isoformat(),
        },
    )
    assert r2.status_code == 200
    d2 = r2.json()
    assert d2["deduplicated"] is False

    session.expire_all()
    out_tx2 = session.get(Transaction, d2["id"])
    paired_in = session.get(Transaction, existing_in.id)
    assert out_tx2.transfer_pair_id == paired_in.id
    assert paired_in.transfer_pair_id == out_tx2.id
    assert paired_in.kind == "transfer"


def test_parse_receipt_coercion_and_category_kind_filtering():
    settings = Settings(api_token="test-token", llm_models="m1")

    # 1. String "false" for is_receipt must evaluate to False
    with _mock_openai_client({"is_receipt": "false", "confidence": "high", "amount_idr": 10000}) as http:
        out_false = parse_receipt_image(FAKE_JPEG, "image/jpeg", settings, http=http)
    assert out_false.is_receipt is False

    # 2. Trailing ,00 / .00 stripped from formatted currency amounts & income category mismatch dropped
    with _mock_openai_client(
        {
            "is_receipt": "true",
            "confidence": "high",
            "wallet": "BRImo",
            "direction": "in",
            "kind": "income",
            "amount_idr": "Rp 18.000,00",
            "suggested_category": "Makan",  # spending category on income -> must be None
        }
    ) as http:
        out_inc = parse_receipt_image(FAKE_JPEG, "image/jpeg", settings, http=http)
    assert out_inc.is_receipt is True
    assert out_inc.amount_idr == 18000
    assert out_inc.suggested_category is None

    # 3. Valid income category kept for income; transfer always has suggested_category=None
    with _mock_openai_client(
        {
            "is_receipt": True,
            "confidence": "high",
            "wallet": "Jago",
            "direction": "in",
            "kind": "income",
            "amount_idr": "18000.00",
            "suggested_category": "Kiriman",
        }
    ) as http:
        out_inc_ok = parse_receipt_image(FAKE_JPEG, "image/jpeg", settings, http=http)
    assert out_inc_ok.amount_idr == 18000
    assert out_inc_ok.suggested_category == "Kiriman"

    with _mock_openai_client(
        {
            "is_receipt": True,
            "confidence": "high",
            "wallet": "ShopeePay",
            "direction": "out",
            "kind": "transfer",
            "target_wallet": "BRImo",
            "amount_idr": 50000,
            "suggested_category": "Makan",
        }
    ) as http:
        out_trf = parse_receipt_image(FAKE_JPEG, "image/jpeg", settings, http=http)
    assert out_trf.kind == "transfer"
    assert out_trf.suggested_category is None


def test_parse_receipt_sse_chunk_stream_from_9router():
    """9Router `daily` returns SSE `data:` chunks even for non-streaming requests."""
    sse_body = (
        'data: {"id":"c1","object":"chat.completion.chunk","choices":[{"delta":{"content":"{\\"is_receipt\\": true, \\"wallet\\": \\"ShopeePay\\", "}}]}\n\n'
        'data: {"id":"c2","object":"chat.completion.chunk","choices":[{"delta":{"content":"\\"kind\\": \\"transfer\\", \\"target_wallet\\": \\"Jago\\", \\"amount_idr\\": 25000}"}}]}\n\n'
        "data: [DONE]\n\n"
    )

    def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(200, text=sse_body, headers={"content-type": "text/event-stream"})

    settings = Settings(database_url="sqlite:///:memory:", api_token="t", llm_base_url="http://llm/v1", llm_models="daily")
    with httpx.Client(transport=httpx.MockTransport(handler)) as http:
        out = parse_receipt_image(FAKE_JPEG, "image/jpeg", settings, http=http)
    assert out.is_receipt is True
    assert out.wallet == "ShopeePay"
    assert out.kind == "transfer"
    assert out.target_wallet == "Jago"
    assert out.amount_idr == 25000

