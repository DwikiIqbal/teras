from pathlib import Path

from alembic import command
from alembic.config import Config
from sqlalchemy import create_engine, inspect, text

INI = Path(__file__).resolve().parents[1] / "alembic.ini"


def test_upgrade_creates_tables_and_seed(tmp_path, monkeypatch):
    url = f"sqlite+pysqlite:///{(tmp_path / 'm.db').as_posix()}"
    monkeypatch.setenv("PP_DATABASE_URL", url)
    command.upgrade(Config(str(INI)), "head")
    eng = create_engine(url)
    names = set(inspect(eng).get_table_names())
    assert {"raw_notification", "wallet", "category"} <= names
    with eng.connect() as c:
        assert c.execute(text("select count(*) from wallet")).scalar() == 13  # 12 app wallets + Gmail (0008)
        assert c.execute(text("select count(*) from category")).scalar() == 12  # 8 spending + 4 income (0009)
        assert c.execute(text("select count(*) from category where kind = 'income'")).scalar() == 4
    eng.dispose()


def test_migration_0002_adds_user_note_and_wallets(tmp_path, monkeypatch):
    url = f"sqlite+pysqlite:///{(tmp_path / 'm2.db').as_posix()}"
    monkeypatch.setenv("PP_DATABASE_URL", url)
    cfg = Config(str(INI))

    # Simulate an existing Plan 1 database at 0001_initial with only the original 6 wallets.
    command.upgrade(cfg, "0001_initial")
    eng = create_engine(url)
    new_wallets = ("GoPay", "JakOne", "LinkAja", "Yup", "Stockbit", "EmasDigi")
    with eng.begin() as c:
        c.execute(text("DELETE FROM wallet WHERE name IN ('GoPay','JakOne','LinkAja','Yup','Stockbit','EmasDigi')"))
        assert c.execute(text("SELECT count(*) FROM wallet")).scalar() == 6
        c.execute(text(
            "INSERT INTO raw_notification (package, notification_key, title, text, big_text, posted_at, received_at, status) "
            "VALUES ('id.dana', 'k1', 'Bayar', 'Rp10.000', NULL, '2026-12-11 05:00:00', '2026-12-11 05:00:01', 'needs_review')"
        ))

    command.upgrade(cfg, "0002_raw_notes")

    cols = {col["name"]: col for col in inspect(eng).get_columns("raw_notification")}
    assert "user_note" in cols
    assert cols["user_note"]["nullable"] is True

    with eng.connect() as c:
        wallets = {row[0] for row in c.execute(text("SELECT name FROM wallet")).all()}
        assert set(new_wallets) <= wallets
        assert len(wallets) == 12
        assert c.execute(text("SELECT user_note FROM raw_notification WHERE notification_key = 'k1'")).scalar() is None
        assert c.execute(text("SELECT version_num FROM alembic_version")).scalar() == "0002_raw_notes"

    command.downgrade(cfg, "0001_initial")
    assert "user_note" not in {col["name"] for col in inspect(eng).get_columns("raw_notification")}
    command.upgrade(cfg, "head")
    assert "user_note" in {col["name"] for col in inspect(eng).get_columns("raw_notification")}
    eng.dispose()


def test_migration_head_creates_app_setting(tmp_path, monkeypatch):
    url = f"sqlite+pysqlite:///{(tmp_path / 'm5.db').as_posix()}"
    monkeypatch.setenv("PP_DATABASE_URL", url)
    command.upgrade(Config(str(INI)), "head")
    eng = create_engine(url)
    assert "app_setting" in inspect(eng).get_table_names()
    eng.dispose()


def test_migration_head_creates_asset_and_transaction_external_id(tmp_path, monkeypatch):
    url = f"sqlite+pysqlite:///{(tmp_path / 'm6.db').as_posix()}"
    monkeypatch.setenv("PP_DATABASE_URL", url)
    command.upgrade(Config(str(INI)), "head")
    eng = create_engine(url)
    assert "asset" in inspect(eng).get_table_names()
    assert "external_id" in {col["name"] for col in inspect(eng).get_columns("transaction")}
    eng.dispose()


def test_migration_head_adds_llm_tries(tmp_path, monkeypatch):
    url = f"sqlite+pysqlite:///{(tmp_path / 'm7.db').as_posix()}"
    monkeypatch.setenv("PP_DATABASE_URL", url)
    command.upgrade(Config(str(INI)), "head")
    eng = create_engine(url)
    assert "llm_tries" in {col["name"] for col in inspect(eng).get_columns("transaction")}
    eng.dispose()


def test_migration_head_creates_gmail_tables(tmp_path, monkeypatch):
    url = f"sqlite+pysqlite:///{(tmp_path / 'm8.db').as_posix()}"
    monkeypatch.setenv("PP_DATABASE_URL", url)
    command.upgrade(Config(str(INI)), "head")
    eng = create_engine(url)
    assert {"raw_email", "imap_cursor", "inbox_prompt"} <= set(inspect(eng).get_table_names())
    eng.dispose()


def test_migration_0004_creates_money_tables(tmp_path, monkeypatch):
    url = f"sqlite+pysqlite:///{(tmp_path / 'm4.db').as_posix()}"
    monkeypatch.setenv("PP_DATABASE_URL", url)
    command.upgrade(Config(str(INI)), "0004_duit")
    eng = create_engine(url)
    tables = set(inspect(eng).get_table_names())
    assert {"transaction", "merchant_rule", "goal", "goal_contribution", "bibit_snapshot", "reptile_entry"} <= tables
    cols = {c["name"] for c in inspect(eng).get_columns("transaction")}
    assert {"wallet_id", "amount_idr", "category_source", "kind", "investment_type", "transfer_pair_id"} <= cols
    eng.dispose()


def test_migration_0003_creates_task_tables_and_manual_source(tmp_path, monkeypatch):
    url = f"sqlite+pysqlite:///{(tmp_path / 'm3.db').as_posix()}"
    monkeypatch.setenv("PP_DATABASE_URL", url)
    command.upgrade(Config(str(INI)), "0003_tugas")
    eng = create_engine(url)
    assert {"task_source", "task"} <= set(inspect(eng).get_table_names())
    with eng.connect() as c:
        assert c.execute(text("select kind from task_source where name='Manual'")).scalar() == "manual"
    eng.dispose()


def test_migration_head_creates_hermes_tables(tmp_path, monkeypatch):
    url = f"sqlite+pysqlite:///{(tmp_path / 'mh.db').as_posix()}"
    monkeypatch.setenv("PP_DATABASE_URL", url)
    command.upgrade(Config(str(INI)), "head")
    eng = create_engine(url)
    assert {"agent_confirmation", "hermes_message", "agent_event", "service_heartbeat"} <= set(inspect(eng).get_table_names())
    eng.dispose()


def test_all_migration_revision_ids_fit_postgres_varchar_32():
    from alembic.script import ScriptDirectory

    scripts = ScriptDirectory.from_config(Config(str(INI)))
    for rev in scripts.walk_revisions():
        assert len(rev.revision) <= 32, f"{rev.revision} exceeds alembic_version VARCHAR(32)"
