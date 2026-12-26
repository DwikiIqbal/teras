"""Import from a Realbyte Money Manager backup (.mmbak, a SQLite file the owner exports from the app).

The file is opened read-only. Transactions from `since` on become Transaction rows (source "money_manager",
external_id "mm:<uid>"); rows that match one already captured from a notification are skipped. Every account's
balance (all history) replaces the Asset table rows.
"""
from __future__ import annotations

import datetime as dt
import re
import sqlite3
from dataclasses import dataclass, field
from pathlib import Path
from zoneinfo import ZoneInfo

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.models import Asset, Category, Transaction, Wallet

WIB = ZoneInfo("Asia/Jakarta")

DO_TYPE = {"0": "income", "1": "expense", "3": "transfer_out", "4": "transfer_in"}
SIGN = {"income": 1, "expense": -1, "transfer_out": -1, "transfer_in": 1}

# Money Manager account name (lowercase) → existing wallet; unknown accounts become a wallet of their own name.
WALLET_FOR_ASSET = {
    "tunai": "Tunai", "bank bri": "BRImo", "bri": "BRImo", "brimo": "BRImo", "bank dki": "JakOne", "jakone": "JakOne",
    "gopay": "GoPay", "shopee pay": "ShopeePay", "shopeepay": "ShopeePay", "dana": "DANA", "jago": "Jago",
    "bank jago": "Jago", "bibit": "Bibit", "pluang": "EmasDigi", "emasdigi": "EmasDigi", "emas digi": "EmasDigi",
    "stockbit": "Stockbit", "linkaja": "LinkAja", "yup": "Yup",
}
WALLET_KIND_FOR_GROUP = {"Bank": "bank", "Kartu debit": "bank", "Tunai": "cash", "Investasi": "investment",
                         "Tabungan": "investment"}

# Money Manager category (emoji stripped, lowercase) → app category; anything else is Lainnya.
CATEGORY_MAP = {
    "makanan": "Makan", "makan": "Makan", "transportasi": "Transport", "transport": "Transport",
    "pendidikan": "Kuliah", "langganan": "Langganan", "pulsa": "Kebutuhan", "kecantikan": "Kebutuhan",
    "pakaian": "Kebutuhan", "kesehatan": "Kebutuhan", "kebutuhan harian": "Kebutuhan", "belanja": "Kebutuhan",
    "bioskop": "Hiburan", "game": "Hiburan", "kehidupan sosial": "Hiburan", "hiburan": "Hiburan",
    "elektronik": "Elektronik",
}


@dataclass(frozen=True)
class MmAsset:
    uid: str
    name: str
    group: str
    balance_idr: int
    order: int


@dataclass(frozen=True)
class MmRow:
    uid: str
    kind: str  # income | expense | transfer_out | transfer_in
    asset: str
    counter_asset: str | None
    amount_idr: int
    category: str | None
    note: str | None
    occurred_at: dt.datetime
    local_date: dt.date


@dataclass
class MmData:
    assets: list[MmAsset]
    rows: list[MmRow]
    as_of: dt.datetime | None


@dataclass
class ImportReport:
    added: int = 0
    duplicates: int = 0
    already_imported: int = 0
    assets: list[tuple[str, int]] = field(default_factory=list)


def clean_name(raw: str | None) -> str | None:
    """'🍜 Makanan' → 'Makanan'."""
    if not raw:
        return None
    text = re.sub(r"\s+", " ", re.sub(r"[^\w\s]", "", raw)).strip()
    return text or None


def _ms(value) -> dt.datetime:
    return dt.datetime.fromtimestamp(int(float(value)) / 1000, tz=dt.timezone.utc)


def read_mmbak(path: str | Path) -> MmData:
    conn = sqlite3.connect(f"file:{Path(path).as_posix()}?mode=ro", uri=True)
    try:
        groups = dict(conn.execute("select uid, ACC_GROUP_NAME from ASSETGROUP"))
        raw_assets = conn.execute("select uid, NIC_NAME, groupUid, coalesce(ORDERSEQ, 0) from ASSETS").fetchall()
        names = {uid: name for uid, name, _, _ in raw_assets}
        cats = dict(conn.execute("select uid, NAME from ZCATEGORY"))
        rows: list[MmRow] = []
        balance: dict[str, int] = {}
        utimes: list[int] = []
        for uid, asset, to, ctg, content, zdate, wdate, do_type, money, utime in conn.execute(
                "select uid, assetUid, toAssetUid, ctgUid, ZCONTENT, ZDATE, WDATE, DO_TYPE, ZMONEY, UTIME "
                "from INOUTCOME where coalesce(IS_DEL, 0) = 0"):
            kind = DO_TYPE.get(str(do_type))
            if kind is None or asset not in names:
                continue
            amount = round(float(money or 0))
            balance[asset] = balance.get(asset, 0) + SIGN[kind] * amount
            if utime:
                utimes.append(int(utime))
            occurred = _ms(zdate)
            local = dt.date.fromisoformat(wdate) if wdate else occurred.astimezone(WIB).date()
            rows.append(MmRow(uid=str(uid), kind=kind, asset=names[asset], counter_asset=names.get(to),
                              amount_idr=amount, category=clean_name(cats.get(ctg)),
                              note=(content or "").strip() or None, occurred_at=occurred, local_date=local))
        assets = [MmAsset(uid=str(uid), name=name, group=groups.get(g, "Lainnya"), balance_idr=balance.get(uid, 0),
                          order=int(order)) for uid, name, g, order in raw_assets]
        as_of = _ms(max(utimes)) if utimes else None
        return MmData(assets=assets, rows=rows, as_of=as_of)
    finally:
        conn.close()


def _kind(row: MmRow) -> tuple[str, str | None]:
    if row.kind == "income":
        return "income", None
    if row.kind == "expense":
        return "spending", None
    other = (row.counter_asset or "").lower()
    out = row.kind == "transfer_out"
    if other == "bibit":
        return "investment", "bibit_in" if out else "bibit_out"
    if "reptil" in other:
        return "investment", "reptile_capital" if out else "reptile_profit"
    return "transfer", None


def import_money_manager(session: Session, data: MmData, since: dt.date) -> ImportReport:
    report = ImportReport()
    group_of = {a.name: a.group for a in data.assets}
    wallets = {w.name: w.id for w in session.scalars(select(Wallet))}
    categories = {c.name: c.id for c in session.scalars(select(Category))}
    imported = set(session.scalars(select(Transaction.external_id).where(Transaction.external_id.is_not(None))))
    matched: set[int] = set()

    def wallet_id(asset: str) -> int:
        name = WALLET_FOR_ASSET.get(asset.strip().lower(), asset.strip())
        if name not in wallets:
            w = Wallet(name=name, kind=WALLET_KIND_FOR_GROUP.get(group_of.get(asset, ""), "other"))
            session.add(w)
            session.flush()
            wallets[name] = w.id
        return wallets[name]

    for row in sorted(data.rows, key=lambda r: r.occurred_at):
        if row.local_date < since:
            continue
        ext = f"mm:{row.uid}"
        if ext in imported:
            report.already_imported += 1
            continue
        wid = wallet_id(row.asset)
        direction = "in" if row.kind in ("income", "transfer_in") else "out"
        day_start = dt.datetime.combine(row.local_date, dt.time(), WIB)
        twin = session.scalar(select(Transaction.id).where(
            Transaction.wallet_id == wid, Transaction.direction == direction, Transaction.amount_idr == row.amount_idr,
            Transaction.source != "money_manager", Transaction.occurred_at >= day_start,
            Transaction.occurred_at < day_start + dt.timedelta(days=1), Transaction.id.not_in(matched or {0})))
        if twin is not None:
            matched.add(twin)
            report.duplicates += 1
            continue
        kind, itype = _kind(row)
        category_id = categories.get(CATEGORY_MAP.get((row.category or "").lower(), "Lainnya")) if kind == "spending" else None
        session.add(Transaction(
            wallet_id=wid, direction=direction, amount_idr=row.amount_idr,
            counterparty=row.note or (row.counter_asset if kind in ("transfer", "investment") else row.category),
            category_id=category_id, category_source="user" if category_id else None, kind=kind,
            investment_type=itype, occurred_at=row.occurred_at, source="money_manager", external_id=ext))
        imported.add(ext)
        report.added += 1

    as_of = data.as_of or dt.datetime.now(dt.timezone.utc)
    existing = {a.external_id: a for a in session.scalars(select(Asset))}
    for a in data.assets:
        ext = f"mm:{a.uid}"
        row = existing.get(ext) or Asset(external_id=ext)
        row.name, row.group_name, row.balance_idr, row.order_seq, row.as_of = a.name, a.group, a.balance_idr, a.order, as_of
        session.add(row)
        report.assets.append((a.name, a.balance_idr))
    session.commit()
    return report
