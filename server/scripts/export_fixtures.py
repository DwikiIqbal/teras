"""Print captured raw notifications as fixture lines, grouped by package.

Run on the server (the image has no scripts/ dir, so pipe it in):
    docker compose exec -T api python - < scripts/export_fixtures.py > raw_export.jsonl

Output contains the owner's real transactions: keep it in the local repo only, never push.
"""
import json

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.config import get_settings
from app.db import make_engine
from app.models import RawNotification


def main() -> None:
    engine = make_engine(get_settings().database_url)
    try:
        with Session(engine) as session:
            rows = session.scalars(select(RawNotification).order_by(RawNotification.package, RawNotification.posted_at))
            for r in rows:
                raw = {"package": r.package, "title": r.title, "text": r.text, "big_text": r.big_text,
                       "posted_at": r.posted_at.isoformat()}
                print(json.dumps({"raw": raw}, ensure_ascii=False))
    finally:
        engine.dispose()


if __name__ == "__main__":
    main()
