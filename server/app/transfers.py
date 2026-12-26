"""Own-wallet transfers (spec §8): moving money between my wallets is neither spending nor income."""
import re
from datetime import timedelta

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.models import INVESTMENT_TYPE_BY_WALLET, RawNotification, Transaction, Wallet

PAIR_WINDOW = timedelta(minutes=15)
_OWN_WALLET = re.compile(r"dana|shopeepay|gopay|jago|brimo|\bbri\b|jakone|\bdki\b|linkaja")
_MOVE_WORDS = re.compile(r"top ?up|isi saldo|transfer ke")
# Money in that says it is a top-up ("Pengisian saldo ... ShopeePay-mu") came from one of the owner's wallets.
_TOP_UP_IN = re.compile(r"pengisian saldo|isi saldo|top ?up")
# Sending to an own-wallet account in the owner's own name ("BANK JAGO DWIKI IQBAL KHADAFI") is moving money.
_OWNER_NAME = re.compile(r"dwiki iqbal")


# Own wallet named in a counterparty -> wallet row name.
_TARGET_WALLET = [(re.compile(r"jago"), "Jago"), (re.compile(r"brimo|\bbri\b"), "BRImo"), (re.compile(r"\bdana\b"), "DANA"),
                  (re.compile(r"gopay"), "GoPay"), (re.compile(r"shopeepay"), "ShopeePay"),
                  (re.compile(r"\bdki\b|jakone"), "JakOne"), (re.compile(r"linkaja"), "LinkAja")]
LEG_PREFIX = "leg:"
# A top-up's credit can be smaller than the debit by the admin fee (BRImo Rp20.250 -> ShopeePay Rp19.500).
FEE_MAX = 5_000


def target_wallet(counterparty: str | None) -> str | None:
    c = (counterparty or "").lower()
    return next((name for rx, name in _TARGET_WALLET if rx.search(c)), None)


def create_incoming_leg(session: Session, tx: Transaction, wallet_name: str) -> Transaction | None:
    """The other side of an own-wallet move whose receiving app never notified (marked by external_id leg:<id>)."""
    wid = session.scalar(select(Wallet.id).where(Wallet.name == wallet_name))
    if wid is None or wid == tx.wallet_id:
        return None
    source_name = session.get(Wallet, tx.wallet_id).name
    leg = Transaction(wallet_id=wid, direction="in", amount_idr=tx.amount_idr, counterparty=source_name,
                      kind="transfer", occurred_at=tx.occurred_at, source="notification",
                      external_id=f"{LEG_PREFIX}{tx.id}")
    session.add(leg)
    session.flush()
    tx.kind = "transfer"
    tx.transfer_pair_id, leg.transfer_pair_id = leg.id, tx.id
    tx.category_id = tx.category_source = None
    return leg


def unpair(session: Session, tx: Transaction) -> None:
    """tx is no longer a move between own wallets: break the pair. A synthetic leg goes away unless a real
    notification was folded into it (then it stays as that real credit); a real partner gets its plain kind."""
    partner = session.get(Transaction, tx.transfer_pair_id) if tx.transfer_pair_id else None
    tx.transfer_pair_id = None
    if partner is None:
        return
    partner.transfer_pair_id = None
    plain = "spending" if partner.direction == "out" else "income"
    if (partner.external_id or "").startswith(LEG_PREFIX):
        absorbed = session.scalar(select(RawNotification.id).where(RawNotification.transaction_id == partner.id))
        if absorbed is None:
            session.delete(partner)
            session.flush()
            return
        partner.external_id = None
    if partner.kind == "transfer":
        partner.kind = plain


def _is_top_up_text(counterparty: str | None) -> bool:
    c = (counterparty or "").lower()
    return bool(_OWN_WALLET.search(c) and (_MOVE_WORDS.search(c) or _OWNER_NAME.search(c)))


def detect_transfer(session: Session, tx: Transaction) -> bool:
    """Mark tx (and its other leg, if found) as kind="transfer". Returns True when it is a transfer.

    Only notification rows pair: a typed cash entry or an imported row next to an unrelated e-wallet credit of the
    same amount is not a transfer (the owner can still tag one by hand).
    """
    if tx.source == "gmail":
        # A bank's receipt mail for a top-up (BRImo's own push may never come): pair with the wallet's credit.
        partner = _fee_partner(session, tx)
        if partner is not None:
            pair_legs(tx, partner)
            return True
        return tx.kind == "transfer"
    if tx.source not in ("notification", "receipt"):
        return False
    invest_wallets = dict(session.execute(
        select(Wallet.id, Wallet.name).where(Wallet.name.in_(INVESTMENT_TYPE_BY_WALLET))).all())
    other_dir = "in" if tx.direction == "out" else "out"
    candidates = session.scalars(
        select(Transaction).where(
            Transaction.id != tx.id,
            Transaction.direction == other_dir,
            Transaction.amount_idr == tx.amount_idr,
            Transaction.wallet_id != tx.wallet_id,  # a refund into the same wallet is not a transfer
            Transaction.transfer_pair_id.is_(None),
            Transaction.source.in_(("notification", "receipt")),
            # spending/income, or a leg its own text already marked as a top-up that is still waiting for its pair
            Transaction.kind.in_(("spending", "income", "transfer"))
            | (Transaction.kind == "investment") & Transaction.wallet_id.in_(invest_wallets or {0}),
            Transaction.goal_id.is_(None),
            Transaction.occurred_at >= tx.occurred_at - PAIR_WINDOW,
            Transaction.occurred_at <= tx.occurred_at + PAIR_WINDOW,
        )
    ).all()
    if candidates:
        other = min(candidates, key=lambda t: abs(t.occurred_at - tx.occurred_at))
        tx.kind = other.kind = "transfer"
        tx.transfer_pair_id, other.transfer_pair_id = other.id, tx.id
        tx.category_id = other.category_id = None
        tx.category_source = other.category_source = None
        tx.investment_type = other.investment_type = None
        _mark_investment_pair(tx, other, invest_wallets)
        return True
    fee_partner = _fee_partner(session, tx)
    if fee_partner is not None:
        pair_legs(tx, fee_partner)
        return True
    if tx.wallet_id in invest_wallets:
        types = INVESTMENT_TYPE_BY_WALLET[invest_wallets[tx.wallet_id]]
        tx.kind, tx.investment_type = "investment", types[0] if tx.direction == "in" else types[1]
        tx.category_id = tx.category_source = None
        return True
    if tx.direction == "out" and _is_top_up_text(tx.counterparty):
        target = target_wallet(tx.counterparty)
        if target and _OWNER_NAME.search((tx.counterparty or "").lower()) and create_incoming_leg(session, tx, target):
            return True
        tx.kind = "transfer"
        tx.category_id = tx.category_source = None
        return True
    if tx.direction == "in" and _TOP_UP_IN.search((tx.counterparty or "").lower()):
        tx.kind = "transfer"  # waits for its source; never income
        tx.category_id = tx.category_source = None
        return True
    return False


def pair_legs(a: Transaction, b: Transaction) -> None:
    for t in (a, b):
        t.kind, t.category_id, t.category_source, t.investment_type = "transfer", None, None, None
    a.transfer_pair_id, b.transfer_pair_id = b.id, a.id


def _wallet_name(session: Session, wallet_id: int) -> str | None:
    w = session.get(Wallet, wallet_id)
    return w.name if w else None


def _fee_partner(session: Session, tx: Transaction) -> Transaction | None:
    """The other side of a top-up that names its target wallet ("Top Up ShopeePay"), the credit being at most
    FEE_MAX smaller. Only top-up texts qualify, so an unrelated payment of a close amount never pairs."""
    near = (Transaction.occurred_at >= tx.occurred_at - PAIR_WINDOW,
            Transaction.occurred_at <= tx.occurred_at + PAIR_WINDOW)
    common = (Transaction.id != tx.id, Transaction.transfer_pair_id.is_(None),
              Transaction.source.in_(("notification", "gmail", "receipt")),
              Transaction.goal_id.is_(None), *near)
    if tx.direction == "out":
        target = target_wallet(tx.counterparty) if _is_top_up_text(tx.counterparty) else None
        wid = session.scalar(select(Wallet.id).where(Wallet.name == target)) if target else None
        if wid is None or wid == tx.wallet_id:
            return None
        rows = session.scalars(select(Transaction).where(
            *common, Transaction.wallet_id == wid, Transaction.direction == "in",
            Transaction.kind.in_(("income", "transfer")),
            Transaction.amount_idr <= tx.amount_idr, Transaction.amount_idr >= tx.amount_idr - FEE_MAX)).all()
    else:
        me = _wallet_name(session, tx.wallet_id)
        rows = [t for t in session.scalars(select(Transaction).where(
            *common, Transaction.direction == "out", Transaction.wallet_id != tx.wallet_id,
            Transaction.kind.in_(("spending", "transfer")),
            Transaction.amount_idr >= tx.amount_idr, Transaction.amount_idr <= tx.amount_idr + FEE_MAX)).all()
            if _is_top_up_text(t.counterparty) and target_wallet(t.counterparty) == me]
    return min(rows, key=lambda t: abs(t.occurred_at - tx.occurred_at)) if rows else None


def link_transfer(session: Session, tx: Transaction, other_wallet: str) -> Transaction:
    """The owner says tx moved money to/from other_wallet. Pair with that wallet's side when it is already there
    (a fee apart at most; a Gmail-only row of the bank's receipt moves into that wallet), else add the side as a
    synthetic leg that the wallet's late notification folds into. Raises ValueError for an unknown/same wallet."""
    wid = session.scalar(select(Wallet.id).where(Wallet.name == other_wallet))
    if wid is None or wid == tx.wallet_id:
        raise ValueError(other_wallet)
    unpair(session, tx)
    other_dir = "in" if tx.direction == "out" else "out"
    lo, hi = ((tx.amount_idr - FEE_MAX, tx.amount_idr) if tx.direction == "out"
              else (tx.amount_idr, tx.amount_idr + FEE_MAX))
    gmail = session.scalar(select(Wallet.id).where(Wallet.name == "Gmail"))
    rows = session.scalars(select(Transaction).where(
        Transaction.id != tx.id, Transaction.direction == other_dir, Transaction.transfer_pair_id.is_(None),
        Transaction.goal_id.is_(None), Transaction.amount_idr >= lo, Transaction.amount_idr <= hi,
        Transaction.occurred_at >= tx.occurred_at - PAIR_WINDOW, Transaction.occurred_at <= tx.occurred_at + PAIR_WINDOW,
        (Transaction.wallet_id == wid) | ((Transaction.wallet_id == gmail) & (Transaction.source == "gmail")))).all()
    partner = min(rows, key=lambda t: (t.wallet_id != wid, abs(t.occurred_at - tx.occurred_at)), default=None)
    if partner is None:
        partner = Transaction(wallet_id=wid, direction=other_dir, amount_idr=tx.amount_idr,
                              counterparty=_wallet_name(session, tx.wallet_id), kind="transfer",
                              occurred_at=tx.occurred_at, source="notification", external_id=f"{LEG_PREFIX}{tx.id}")
        session.add(partner)
        session.flush()
    partner.wallet_id = wid
    pair_legs(tx, partner)
    return partner


def _mark_investment_pair(a: Transaction, b: Transaction, invest_wallets: dict[int, str]) -> None:
    """Bank leg of a bank ↔ investment-app pair carries the investment; the app leg stays a transfer (counted once)."""
    for app_leg, bank_leg in ((a, b), (b, a)):
        if app_leg.wallet_id in invest_wallets and bank_leg.wallet_id not in invest_wallets:
            types = INVESTMENT_TYPE_BY_WALLET[invest_wallets[app_leg.wallet_id]]
            bank_leg.kind = "investment"
            bank_leg.investment_type = types[0] if bank_leg.direction == "out" else types[1]
            return
