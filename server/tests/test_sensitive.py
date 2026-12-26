import pytest

from app.models import RawNotification
from app.sensitive import is_one_time_code

ITEM = {"notification_key": "0|id.dana|1|null|1", "package": "id.dana", "big_text": None,
        "posted_at": "2026-12-11T12:40:05+07:00"}


@pytest.mark.parametrize("text", [
    "Kode OTP kamu 482913. Jangan berikan kode ini ke siapa pun.",
    "482913 adalah kode OTP DANA kamu. Berlaku 2 menit.",
    "Kode verifikasi BRImo: 7731. RAHASIA",
    "Your verification code is 55120",
    "OTP untuk transaksi Rp50.000 adalah 908172",
])
def test_codes_are_detected(text):
    assert is_one_time_code("DANA", text)


@pytest.mark.parametrize("text", [
    "Transfer Rp1.250.000 ke BUDI berhasil. Jangan berikan PIN/OTP kepada siapa pun.",
    "Kamu bayar Rp25.000 ke Warung Bu Sri",
    "Top up Rp100.000 berhasil. No. Ref 202612110987",
])
def test_transactions_are_kept(text):
    assert not is_one_time_code("BRImo", text)


def test_otp_notification_is_never_stored(client, auth, session):
    otp = {**ITEM, "title": "DANA", "text": "Kode OTP kamu 482913. Jangan berikan ke siapa pun."}
    tx = {**ITEM, "notification_key": "0|id.dana|2|null|1", "title": "Pembayaran Berhasil",
          "text": "Kamu bayar Rp25.000 ke Warung Bu Sri"}
    r = client.post("/v1/raw-notifications", json={"items": [otp, tx]}, headers=auth)
    assert r.status_code == 200 and r.json()["accepted"] == 1
    assert [row.title for row in session.query(RawNotification)] == ["Pembayaran Berhasil"]
