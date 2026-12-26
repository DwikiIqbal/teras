from app.models import Category, Wallet, seed_reference_data

EXPECTED_WALLETS = {
    ("BRImo", "bank"),
    ("DANA", "ewallet"),
    ("ShopeePay", "ewallet"),
    ("Jago", "bank"),
    ("Tunai", "cash"),
    ("Bibit", "investment"),
    ("GoPay", "ewallet"),
    ("JakOne", "bank"),
    ("LinkAja", "ewallet"),
    ("Yup", "ewallet"),
    ("Stockbit", "investment"),
    ("EmasDigi", "investment"),
}


def test_seed_is_idempotent(session):
    seed_reference_data(session)
    seed_reference_data(session)
    assert session.query(Wallet).count() == 12
    assert session.query(Category).count() == 12  # 8 spending + 4 income


def test_seed_includes_all_13_app_wallets(session):
    new_names = {"GoPay", "JakOne", "LinkAja", "Yup", "Stockbit", "EmasDigi"}
    session.query(Wallet).filter(Wallet.name.in_(new_names)).delete(synchronize_session=False)
    session.commit()
    assert session.query(Wallet).count() == 6

    seed_reference_data(session)
    got = {(w.name, w.kind) for w in session.query(Wallet).all()}
    assert got == EXPECTED_WALLETS
