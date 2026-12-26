from app.models import RawNotification

ITEM = {"notification_key": "0|id.dana|1|null|10123", "package": "id.dana",
        "title": "Pembayaran Berhasil", "text": "Kamu bayar Rp25.000 ke Warung Bu Sri",
        "big_text": None, "posted_at": "2026-12-11T12:40:05+07:00"}


def test_batch_accepted(client, auth):
    r = client.post("/v1/raw-notifications", json={"items": [ITEM]}, headers=auth)
    assert r.status_code == 200 and r.json() == {"accepted": 1, "duplicates": 0}


def test_same_notification_twice_is_duplicate(client, auth):
    client.post("/v1/raw-notifications", json={"items": [ITEM]}, headers=auth)
    r = client.post("/v1/raw-notifications", json={"items": [ITEM, ITEM]}, headers=auth)
    assert r.json() == {"accepted": 0, "duplicates": 2}


def test_posted_at_stored_utc(client, auth, session):
    client.post("/v1/raw-notifications", json={"items": [ITEM]}, headers=auth)
    row = session.query(RawNotification).one()
    assert row.posted_at.replace(tzinfo=None).isoformat() == "2026-12-11T05:40:05"


def test_naive_datetime_rejected(client, auth):
    bad = {**ITEM, "posted_at": "2026-12-11T12:40:05"}
    assert client.post("/v1/raw-notifications", json={"items": [bad]}, headers=auth).status_code == 422


def test_text_stored_verbatim(client, auth, session):
    long = "Transfer ✅ berhasil\nRp1.250.000 ke 🦎 Reptil Jaya " + "x" * 320
    client.post("/v1/raw-notifications", json={"items": [{**ITEM, "big_text": long}]}, headers=auth)
    assert session.query(RawNotification).one().big_text == long


def test_count_by_package(client, auth):
    client.post("/v1/raw-notifications", json={"items": [ITEM]}, headers=auth)
    assert client.get("/v1/raw-notifications/count", headers=auth).json() == {"total": 1, "by_package": {"id.dana": 1}}


def test_repost_with_new_post_time_is_duplicate(client, auth):
    # Android re-posts an updated notification with the same key and a fresh postTime.
    client.post("/v1/raw-notifications", json={"items": [ITEM]}, headers=auth)
    repost = {**ITEM, "posted_at": "2026-12-11T12:41:30+07:00"}
    assert client.post("/v1/raw-notifications", json={"items": [repost]}, headers=auth).json() == {"accepted": 0, "duplicates": 1}


def test_repost_within_same_batch_is_duplicate(client, auth):
    repost = {**ITEM, "posted_at": "2026-12-11T12:42:00+07:00"}
    assert client.post("/v1/raw-notifications", json={"items": [ITEM, repost]}, headers=auth).json() == {"accepted": 1, "duplicates": 1}


def test_same_key_new_content_is_kept(client, auth):
    client.post("/v1/raw-notifications", json={"items": [ITEM]}, headers=auth)
    changed = {**ITEM, "text": "Kamu bayar Rp30.000 ke Warung Bu Sri", "posted_at": "2026-12-11T12:41:00+07:00"}
    assert client.post("/v1/raw-notifications", json={"items": [changed]}, headers=auth).json() == {"accepted": 1, "duplicates": 0}


def test_same_content_hours_later_is_new_transaction(client, auth):
    client.post("/v1/raw-notifications", json={"items": [ITEM]}, headers=auth)
    later = {**ITEM, "posted_at": "2026-12-11T18:40:05+07:00"}
    assert client.post("/v1/raw-notifications", json={"items": [later]}, headers=auth).json() == {"accepted": 1, "duplicates": 0}


def test_nul_character_is_stored_safely(client, auth, session):
    # PostgreSQL text cannot hold U+0000; it must not turn into a 500 that jams the phone's outbox.
    bad = {**ITEM, "text": "Rp25.000\u0000ke Warung", "big_text": "a\u0000b"}
    r = client.post("/v1/raw-notifications", json={"items": [bad]}, headers=auth)
    assert r.status_code == 200 and r.json()["accepted"] == 1
    row = session.query(RawNotification).one()
    assert "\u0000" not in row.text and "\u0000" not in row.big_text
    assert row.text == "Rp25.000�ke Warung"


def test_raw_requires_token(client):
    assert client.post("/v1/raw-notifications", json={"items": [ITEM]}).status_code == 401
    assert client.get("/v1/raw-notifications/count").status_code == 401


def test_batch_over_500_rejected(client, auth):
    items = [{**ITEM, "notification_key": f"k{i}"} for i in range(501)]
    assert client.post("/v1/raw-notifications", json={"items": items}, headers=auth).status_code == 422


def test_post_raw_with_user_note_persists_sanitized(client, auth, session):
    item = {**ITEM, "user_note": "  beli kopi \x00 ☕  "}
    r = client.post("/v1/raw-notifications", json={"items": [item]}, headers=auth)
    assert r.status_code == 200 and r.json() == {"accepted": 1, "duplicates": 0}
    row = session.query(RawNotification).one()
    assert row.user_note == "beli kopi \ufffd ☕"


def test_post_raw_with_blank_user_note_persists_null(client, auth, session):
    item = {**ITEM, "user_note": "   \t\n  "}
    r = client.post("/v1/raw-notifications", json={"items": [item]}, headers=auth)
    assert r.status_code == 200 and r.json() == {"accepted": 1, "duplicates": 0}
    assert session.query(RawNotification).one().user_note is None


def test_repost_updates_null_user_note_without_overwriting_existing(client, auth, session):
    client.post("/v1/raw-notifications", json={"items": [ITEM]}, headers=auth)
    assert session.query(RawNotification).one().user_note is None

    repost_with_note = {**ITEM, "posted_at": "2026-12-11T12:41:00+07:00", "user_note": "beli \x00 teh"}
    r = client.post("/v1/raw-notifications", json={"items": [repost_with_note]}, headers=auth)
    assert r.status_code == 200 and r.json() == {"accepted": 0, "duplicates": 1}
    session.expire_all()
    assert session.query(RawNotification).one().user_note == "beli \ufffd teh"

    repost_different_note = {**ITEM, "posted_at": "2026-12-11T12:41:30+07:00", "user_note": "jangan timpa"}
    r2 = client.post("/v1/raw-notifications", json={"items": [repost_different_note]}, headers=auth)
    assert r2.status_code == 200 and r2.json() == {"accepted": 0, "duplicates": 1}
    session.expire_all()
    assert session.query(RawNotification).one().user_note == "beli \ufffd teh"


def test_same_batch_repost_backfills_null_user_note(client, auth, session):
    repost_with_note = {**ITEM, "posted_at": "2026-12-11T12:41:00+07:00", "user_note": "parkir motor"}
    r = client.post("/v1/raw-notifications", json={"items": [ITEM, repost_with_note]}, headers=auth)
    assert r.status_code == 200 and r.json() == {"accepted": 1, "duplicates": 1}
    assert session.query(RawNotification).one().user_note == "parkir motor"


def test_post_note_attaches_to_existing_raw_and_repost_window(client, auth, session):
    client.post("/v1/raw-notifications", json={"items": [ITEM]}, headers=auth)
    row = session.query(RawNotification).one()

    note_payload = {
        "package": ITEM["package"],
        "notification_key": ITEM["notification_key"],
        "posted_at": ITEM["posted_at"],
        "user_note": "  kopi susu  ",
    }
    r1 = client.post("/v1/raw-notifications/note", json=note_payload, headers=auth)
    assert r1.status_code == 200
    assert r1.json() == {"updated": True, "raw_id": row.id}
    session.expire_all()
    assert session.query(RawNotification).one().user_note == "kopi susu"

    r2 = client.post(
        "/v1/raw-notifications/note",
        json={**note_payload, "posted_at": "2026-12-11T12:41:00+07:00", "user_note": "kopi \x00 gula"},
        headers=auth,
    )
    assert r2.status_code == 200
    assert r2.json() == {"updated": True, "raw_id": row.id}
    session.expire_all()
    assert session.query(RawNotification).one().user_note == "kopi \ufffd gula"

    # Outside 3-min repost window -> 404
    r_outside = client.post(
        "/v1/raw-notifications/note",
        json={**note_payload, "posted_at": "2026-12-11T12:45:00+07:00"},
        headers=auth,
    )
    assert r_outside.status_code == 404

    # Blank note -> 422
    assert client.post("/v1/raw-notifications/note", json={**note_payload, "user_note": "   "}, headers=auth).status_code == 422

    # Unknown key -> 404
    assert client.post("/v1/raw-notifications/note", json={**note_payload, "notification_key": "missing"}, headers=auth).status_code == 404

    # Without token -> 401
    assert client.post("/v1/raw-notifications/note", json=note_payload).status_code == 401


def test_post_note_prefers_exact_timestamp_over_latest_in_window(client, auth, session):
    first = {**ITEM, "text": "Nominal 1", "posted_at": "2026-12-11T12:40:05+07:00"}
    second = {**ITEM, "text": "Nominal 2", "posted_at": "2026-12-11T12:41:05+07:00"}
    client.post("/v1/raw-notifications", json={"items": [first, second]}, headers=auth)
    rows = session.query(RawNotification).order_by(RawNotification.posted_at.asc()).all()
    assert len(rows) == 2

    r_exact = client.post(
        "/v1/raw-notifications/note",
        json={
            "package": ITEM["package"],
            "notification_key": ITEM["notification_key"],
            "posted_at": first["posted_at"],
            "user_note": "catatan pertama",
        },
        headers=auth,
    )
    assert r_exact.status_code == 200 and r_exact.json() == {"updated": True, "raw_id": rows[0].id}

    r_window = client.post(
        "/v1/raw-notifications/note",
        json={
            "package": ITEM["package"],
            "notification_key": ITEM["notification_key"],
            "posted_at": "2026-12-11T12:41:30+07:00",
            "user_note": "catatan terbaru",
        },
        headers=auth,
    )
    assert r_window.status_code == 200 and r_window.json() == {"updated": True, "raw_id": rows[1].id}
