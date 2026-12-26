"""Live balances (spec 2026-12-12 §6): Money Manager balance at import time + every wallet movement since."""
from datetime import datetime, time, timezone
from zoneinfo import ZoneInfo

from sqlalchemy import case, func, select
from sqlalchemy.orm import Session

from app.importers.money_manager import WALLET_FOR_ASSET
from app.models import Asset, Transaction, Wallet

PHONE_WALLET_KINDS = ("bank", "ewallet", "cash")
EPOCH = datetime(1970, 1, 1, tzinfo=timezone.utc)


def _net(session: Session, wallet_id: int, after: datetime, adjustments: bool = True) -> int:
    signed = case((Transaction.direction == "in", Transaction.amount_idr), else_=-Transaction.amount_idr)
    q = select(func.coalesce(func.sum(signed), 0)).where(Transaction.wallet_id == wallet_id,
                                                          Transaction.occurred_at > after)
    if not adjustments:
        q = q.where(Transaction.kind != "adjustment")
    return int(session.scalar(q))


def _today_start(now: datetime, tz: str) -> datetime:
    zone = ZoneInfo(tz)
    return datetime.combine(now.astimezone(zone).date(), time.min, zone).astimezone(timezone.utc)


def wallet_for_asset(name: str) -> str | None:
    return WALLET_FOR_ASSET.get(name.strip().lower())


MANUAL_PREFIX = "manual:"


def live_assets(session: Session, now: datetime, tz: str = "Asia/Jakarta") -> dict:
    wallets = {w.name: w for w in session.scalars(select(Wallet))}
    rows = list(session.scalars(select(Asset).order_by(Asset.balance_idr.desc(), Asset.order_seq)))
    day0 = _today_start(now, tz)
    items, covered = [], set()
    for a in rows:
        manual = a.external_id.startswith(MANUAL_PREFIX)
        w = wallets.get(a.external_id[len(MANUAL_PREFIX):] if manual else (wallet_for_asset(a.name) or ""))
        bal, today = a.balance_idr, 0
        if w is not None:
            covered.add(w.name)
            bal += _net(session, w.id, a.as_of)
            today = _net(session, w.id, max(day0, a.as_of), adjustments=False)
        items.append({"name": a.name, "group": a.group_name, "wallet": w.name if w else None, "balance_idr": bal,
                      "change_today_idr": today, "needs_opening": False})
    since = max((a.as_of for a in rows if not a.external_id.startswith(MANUAL_PREFIX)), default=EPOCH)
    for w in wallets.values():
        if w.name in covered or w.kind not in PHONE_WALLET_KINDS:
            continue
        moved = session.scalar(select(func.count()).where(Transaction.wallet_id == w.id,
                                                          Transaction.occurred_at > since))
        if moved:
            items.append({"name": w.name, "group": "Belum diisi", "wallet": w.name,
                          "balance_idr": _net(session, w.id, since),
                          "change_today_idr": _net(session, w.id, max(day0, since), adjustments=False),
                          "needs_opening": True})
    return {"total_idr": sum(i["balance_idr"] for i in items),
            "change_today_idr": sum(i["change_today_idr"] for i in items),
            "as_of": max((a.as_of for a in rows), default=None), "items": items}


class UnknownAsset(Exception):
    pass


class NoWallet(Exception):
    pass


def set_balance(session: Session, name: str, balance_idr: int, now: datetime) -> dict:
    """Record the difference to the owner's real balance as an adjustment (never spending or income)."""
    item = next((i for i in live_assets(session, now)["items"] if i["name"] == name), None)
    if item is None:
        raise UnknownAsset(name)
    if item["wallet"] is None:
        row = session.scalar(select(Asset).where(Asset.name == name))
        if row is None:
            raise UnknownAsset(name)
        row.balance_idr = balance_idr
        row.as_of = now
        session.flush()
        return next(i for i in live_assets(session, now)["items"] if i["name"] == name)
    if item["needs_opening"]:
        session.add(Asset(external_id=f"{MANUAL_PREFIX}{item['wallet']}", name=item["wallet"], group_name="Manual",
                          balance_idr=balance_idr, order_seq=999, as_of=now))
        session.flush()
        return next(i for i in live_assets(session, now)["items"] if i["name"] == name)
    diff = balance_idr - item["balance_idr"]
    if diff:
        wid = session.scalar(select(Wallet.id).where(Wallet.name == item["wallet"]))
        session.add(Transaction(wallet_id=wid, direction="in" if diff > 0 else "out", amount_idr=abs(diff),
                                counterparty="Penyesuaian saldo", kind="adjustment", occurred_at=now,
                                source="manual"))
        session.flush()
    return next(i for i in live_assets(session, now)["items"] if i["name"] == name)
