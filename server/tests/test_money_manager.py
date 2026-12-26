"""Money Manager (Realbyte) .mmbak import — synthetic backups with the real schema subset, never real data."""
import datetime as dt
import sqlite3

from sqlalchemy import select

from app.importers.money_manager import import_money_manager, read_mmbak
from app.models import Asset, Category, Transaction, Wallet
from app.cli import main as cli_main

WIB = dt.timezone(dt.timedelta(hours=7))


def ms(y, m, d, h=12):
    return str(int(dt.datetime(y, m, d, h, tzinfo=WIB).timestamp() * 1000))


def make_backup(path, rows):
    c = sqlite3.connect(path)
    c.executescript("""
        create table ASSETGROUP (uid text, ACC_GROUP_NAME text, TYPE integer, IS_DEL integer);
        create table ASSETS (uid text, NIC_NAME text, groupUid text, ORDERSEQ integer);
        create table ZCATEGORY (uid text, NAME text, TYPE integer, pUid text);
        create table INOUTCOME (uid text, assetUid text, toAssetUid text, ctgUid text, ZCONTENT text, ZDATE text,
            WDATE text, DO_TYPE text, ZMONEY text, IS_DEL integer, UTIME integer, txUidTrans text);
    """)
    c.executemany("insert into ASSETGROUP values (?,?,?,0)", [("11", "Tunai", 11), ("1", "Bank", 1), ("4", "Tabungan", 4),
                                                              ("8", "Investasi", 8), ("7", "Lainnya", 7)])
    c.executemany("insert into ASSETS values (?,?,?,0)", [("a-tunai", "Tunai", "11"), ("a-bri", "Bank BRI", "1"),
                                                         ("a-bibit", "Bibit", "4"), ("a-rep", "Bisnis reptil", "8"),
                                                         ("a-gopay", "Gopay", "7"), ("a-kartu", "Kartu", "1")])
    c.executemany("insert into ZCATEGORY values (?,?,?,null)", [("c-makan", "\U0001F35C Makanan", 1),
                                                                ("c-trans", "\U0001F696 Transportasi", 1),
                                                                ("c-jajan", "\U0001F911 Uang jajan", 0)])
    c.executemany("insert into INOUTCOME values (?,?,?,?,?,?,?,?,?,?,?,?)", rows)
    c.commit()
    c.close()


def row(uid, typ, asset, amount, day, *, to=None, ctg=None, note=None, deleted=0, month=12, year=2026):
    return (uid, asset, to, ctg, note, ms(year, month, day), f"{year}-{month:02d}-{day:02d}", typ, f"{amount}.0",
            deleted, int(ms(year, month, day)) + 1, None)


ROWS = [
    row("old-in", "0", "a-tunai", 500_000, 20, ctg="c-jajan", month=11),       # before since: balance only
    row("t1", "1", "a-tunai", 25_000, 3, ctg="c-makan", note="Bakso"),
    row("t2", "1", "a-gopay", 12_000, 4, ctg="c-trans", note="Gojek"),
    row("t3", "0", "a-bri", 300_000, 5, ctg="c-jajan"),
    row("t4", "3", "a-bri", 100_000, 6, to="a-bibit"),                        # transfer out BRI → Bibit
    row("t5", "4", "a-bibit", 100_000, 6, to="a-bri"),                        # transfer in Bibit ← BRI
    row("t6", "3", "a-tunai", 50_000, 7, to="a-rep"),                         # modal reptil
    row("t7", "4", "a-rep", 50_000, 7, to="a-tunai"),
    row("t8", "1", "a-tunai", 9_000, 8, ctg="c-makan", deleted=1),            # deleted in Money Manager
]


def test_read_mmbak_assets_balances_and_rows(tmp_path):
    p = tmp_path / "mm.mmbak"
    make_backup(p, ROWS)
    data = read_mmbak(p)
    bal = {a.name: a.balance_idr for a in data.assets}
    assert bal == {"Tunai": 500_000 - 25_000 - 50_000, "Bank BRI": 300_000 - 100_000, "Bibit": 100_000,
                   "Bisnis reptil": 50_000, "Gopay": -12_000, "Kartu": 0}
    assert {a.name: a.group for a in data.assets}["Bibit"] == "Tabungan"
    assert len(data.rows) == 8  # deleted row dropped
    t1 = next(r for r in data.rows if r.uid == "t1")
    assert (t1.kind, t1.asset, t1.amount_idr, t1.category, t1.note) == ("expense", "Tunai", 25_000, "Makanan", "Bakso")
    assert t1.occurred_at == dt.datetime(2026, 12, 3, 5, tzinfo=dt.timezone.utc)
    assert t1.local_date == dt.date(2026, 12, 3)


def test_import_december_maps_wallets_categories_and_investments(tmp_path, session):
    p = tmp_path / "mm.mmbak"
    make_backup(p, ROWS)
    report = import_money_manager(session, read_mmbak(p), since=dt.date(2026, 12, 1))
    assert (report.added, report.duplicates, report.already_imported) == (7, 0, 0)
    txs = {t.external_id: t for t in session.scalars(select(Transaction))}
    assert "mm:old-in" not in txs
    wallet = {w.id: w.name for w in session.scalars(select(Wallet))}
    cat = {c.id: c.name for c in session.scalars(select(Category))}
    t1 = txs["mm:t1"]
    assert (wallet[t1.wallet_id], t1.direction, t1.kind, cat[t1.category_id], t1.category_source, t1.source,
            t1.counterparty) == ("Tunai", "out", "spending", "Makan", "user", "money_manager", "Bakso")
    assert (wallet[txs["mm:t2"].wallet_id], cat[txs["mm:t2"].category_id]) == ("GoPay", "Transport")
    t3 = txs["mm:t3"]
    assert (wallet[t3.wallet_id], t3.direction, t3.kind, t3.category_id) == ("BRImo", "in", "income", None)
    assert (txs["mm:t4"].kind, txs["mm:t4"].investment_type, txs["mm:t4"].direction) == ("investment", "bibit_in", "out")
    assert (wallet[txs["mm:t5"].wallet_id], txs["mm:t5"].kind) == ("Bibit", "transfer")
    assert (txs["mm:t6"].kind, txs["mm:t6"].investment_type) == ("investment", "reptile_capital")
    assert wallet[txs["mm:t7"].wallet_id] == "Bisnis reptil"


def test_import_skips_notification_duplicates_and_is_idempotent(tmp_path, session):
    p = tmp_path / "mm.mmbak"
    make_backup(p, ROWS)
    gopay = session.scalar(select(Wallet.id).where(Wallet.name == "GoPay"))
    session.add(Transaction(wallet_id=gopay, direction="out", amount_idr=12_000, kind="spending", source="notification",
                            occurred_at=dt.datetime(2026, 12, 4, 10, 30, tzinfo=dt.timezone.utc)))
    session.commit()
    first = import_money_manager(session, read_mmbak(p), since=dt.date(2026, 12, 1))
    assert (first.added, first.duplicates) == (6, 1)
    again = import_money_manager(session, read_mmbak(p), since=dt.date(2026, 12, 1))
    assert (again.added, again.duplicates, again.already_imported) == (0, 1, 6)
    assert session.query(Transaction).count() == 7


def test_import_upserts_assets(tmp_path, session):
    p = tmp_path / "mm.mmbak"
    make_backup(p, ROWS)
    import_money_manager(session, read_mmbak(p), since=dt.date(2026, 12, 1))
    make_backup(tmp_path / "mm2.mmbak", ROWS + [row("t9", "0", "a-gopay", 20_000, 9, ctg="c-jajan")])
    report = import_money_manager(session, read_mmbak(tmp_path / "mm2.mmbak"), since=dt.date(2026, 12, 1))
    assets = {a.name: a.balance_idr for a in session.scalars(select(Asset))}
    assert assets["Gopay"] == 8_000 and len(assets) == 6
    assert report.added == 1


def test_assets_endpoint(tmp_path, session, client, auth):
    p = tmp_path / "mm.mmbak"
    make_backup(p, ROWS)
    import_money_manager(session, read_mmbak(p), since=dt.date(2026, 12, 1))
    r = client.get("/v1/assets", headers=auth).json()
    assert r["total_idr"] == 425_000 + 200_000 + 100_000 + 50_000 - 12_000
    assert {k: r["items"][0][k] for k in ("name", "group", "wallet", "balance_idr", "needs_opening")} ==         {"name": "Tunai", "group": "Tunai", "wallet": "Tunai", "balance_idr": 425_000, "needs_opening": False}
    assert [i["name"] for i in r["items"]][-2:] == ["Kartu", "Gopay"]  # largest first, overdrawn last
    assert r["as_of"].startswith("2026-12-07")


def test_assets_endpoint_empty(client, auth):
    assert client.get("/v1/assets", headers=auth).json() == {"total_idr": 0, "change_today_idr": 0, "as_of": None,
                                                                      "items": []}


def test_cli_import_reads_stdin(tmp_path, engine, monkeypatch, capsys):
    p = tmp_path / "mm.mmbak"
    make_backup(p, ROWS)
    import io
    import sys
    monkeypatch.setattr(sys, "stdin", type("S", (), {"buffer": io.BytesIO(p.read_bytes())})())
    monkeypatch.setattr("app.cli.make_engine", lambda url: engine)
    monkeypatch.setattr("app.cli.get_settings", lambda: type("S", (), {"database_url": "x"})())
    assert cli_main(["import-mm", "--since", "2026-12-01"]) == 0
    out = capsys.readouterr().out
    assert "ditambah 7" in out and "duplikat 0" in out and "Tunai" in out
