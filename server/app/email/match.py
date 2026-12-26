"""Turn a parsed receipt email into ledger state without double counting (spec §7).

IDR: enrich the phone row (same direction and amount, ±15 min, compatible source) or create a Gmail-only row.
Foreign currency: attach to the bank/card IDR leg, else wait in Perlu dicek — never an exchange-rate guess.
"""
import re
from datetime import timedelta

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.categorize import categorize
from app.email.parse import parse_email
from app.models import InboxPrompt, RawEmail, Transaction, Wallet, utcnow
from app.money import parse_amount_idr
from app.transfers import detect_transfer, target_wallet

MATCH_WINDOW = timedelta(minutes=15)
GMAIL_WALLET = "Gmail"
# A label of the sender's domain → the phone wallet whose notifications describe the same payment.
SENDER_WALLET = (("dana", "DANA"), ("bri", "BRImo"), ("shopee", "ShopeePay"), ("gojek", "GoPay"),
                 ("gopay", "GoPay"), ("jago", "Jago"))
_STOP = {"noreply", "reply", "mail", "email", "info", "support", "billing", "invoice", "receipts", "statements",
         "notification", "notifications", "berhasil", "pembayaran"}
_WORD = re.compile(r"[a-z]{4,}")
_FEE = re.compile(r"biaya admin\s*(Rp\s?[\d.,]+)", re.IGNORECASE)


def _words(*texts: str | None) -> set[str]:
    return {w for t in texts if t for w in _WORD.findall(t.lower())} - _STOP


def _sender_wallet(sender: str) -> str | None:
    labels = sender.lower().rpartition("@")[2].split(".")  # danamon.co.id is not dana.id
    return next((w for key, w in SENDER_WALLET if key in labels), None)


def _compatible(email: RawEmail, counterparty: str | None, wallet_name: str, tx_counterparty: str | None) -> bool:
    # The wallet's own receipt, or a shop both sides name (a Shopee order paid from BRImo says SHOPEE).
    if _sender_wallet(email.sender) == wallet_name:
        return True
    return bool(_words(email.sender, counterparty) & _words(tx_counterparty))


def _wallet_names(session: Session) -> dict[int, str]:
    return dict(session.execute(select(Wallet.id, Wallet.name)).all())


def _gmail_wallet_id(session: Session) -> int:
    wid = session.scalar(select(Wallet.id).where(Wallet.name == GMAIL_WALLET))
    if wid is None:
        w = Wallet(name=GMAIL_WALLET, kind="other")
        session.add(w)
        session.flush()
        wid = w.id
    return wid


def _near(at):
    return (Transaction.occurred_at >= at - MATCH_WINDOW, Transaction.occurred_at <= at + MATCH_WINDOW)


def _phone_match(session, email, counterparty, direction, amount):
    """The row the owner already has for this payment: a phone notification, a scanned receipt or a typed entry.
    A spending row may already include the mail's Biaya Admin (the owner added it by hand)."""
    names = _wallet_names(session)
    fee = _FEE.search(email.text_body or "") if direction == "out" else None
    amounts = {amount, amount + ((parse_amount_idr(fee.group(1)) or 0) if fee else 0)}
    rows = session.scalars(select(Transaction).where(
        Transaction.source.in_(("notification", "receipt", "manual")), Transaction.direction == direction,
        Transaction.amount_idr.in_(amounts), *_near(email.received_at))).all()
    rows = [t for t in rows if _compatible(email, counterparty, names.get(t.wallet_id, ""), t.counterparty)]
    return min(rows, key=lambda t: (t.amount_idr - amount, abs(t.occurred_at - email.received_at)), default=None)


def _gmail_row(session, email, direction, amount):
    """An earlier receipt for the same payment (the wallet's and the shop's mail): same amount, ±15 min."""
    rows = session.scalars(select(Transaction).where(
        Transaction.source == "gmail", Transaction.direction == direction, Transaction.amount_idr == amount,
        *_near(email.received_at))).all()
    return min(rows, key=lambda t: abs(t.occurred_at - email.received_at), default=None)


def close_prompts(session: Session, transaction_id: int) -> None:
    """The owner answered elsewhere (Detail, the phone's own prompt): stop asking from the inbox."""
    for p in session.scalars(select(InboxPrompt).where(InboxPrompt.transaction_id == transaction_id,
                                                       InboxPrompt.done_at.is_(None))):
        p.done_at = utcnow()


def _label_foreign(email: RawEmail, tx: Transaction) -> None:
    label = f"{email.original_currency} {email.original_amount_minor / 100:.2f}"
    tx.note = f"{tx.note} · {label}" if tx.note else label
    email.status, email.transaction_id = "enriched", tx.id


def attach_waiting_foreign(session: Session, tx: Transaction) -> None:
    """A bank leg that arrives after its USD receipt: settle the receipt waiting in Perlu dicek."""
    waiting = session.scalars(select(RawEmail).where(
        RawEmail.status == "needs_review", RawEmail.original_currency.is_not(None),
        RawEmail.received_at >= tx.occurred_at - MATCH_WINDOW, RawEmail.received_at <= tx.occurred_at + MATCH_WINDOW))
    for email in sorted(waiting, key=lambda e: abs(e.received_at - tx.occurred_at)):
        p = parse_email(email.sender, email.subject, email.text_body)
        if p.direction == tx.direction and _words(email.sender, p.counterparty) & _words(tx.counterparty):
            _label_foreign(email, tx)
            return


def phone_row_for_amount(session: Session, email: RawEmail, direction: str, amount: int) -> Transaction | None:
    """The bank row the owner means when typing the IDR amount of a foreign receipt."""
    rows = session.scalars(select(Transaction).where(
        Transaction.source == "notification", Transaction.direction == direction, Transaction.amount_idr == amount,
        *_near(email.received_at))).all()
    return min(rows, key=lambda t: abs(t.occurred_at - email.received_at), default=None)


def _bank_leg(session, email, counterparty, direction):
    rows = session.scalars(select(Transaction).where(
        Transaction.source == "notification", Transaction.direction == direction, *_near(email.received_at))).all()
    rows = [t for t in rows if _words(email.sender, counterparty) & _words(t.counterparty)]
    return min(rows, key=lambda t: abs(t.occurred_at - email.received_at), default=None)


def process_email(session: Session, email: RawEmail) -> None:
    if email.status != "received":
        return  # already handled (idempotent)
    p = parse_email(email.sender, email.subject, email.text_body)
    if p.currency and p.currency != "IDR":
        email.original_currency, email.original_amount_minor = p.currency, p.amount_minor
    if p.status != "parsed":
        email.status = p.status
        return
    if p.currency != "IDR":
        tx = _bank_leg(session, email, p.counterparty, p.direction)
        if tx is None:
            email.status = "needs_review"  # the owner types the IDR amount from the bank statement
            return
        _label_foreign(email, tx)
        return
    amount = p.amount_minor // 100
    tx = _phone_match(session, email, p.counterparty, p.direction, amount) or _gmail_row(session, email, p.direction,
                                                                                         amount)
    if tx is not None:
        email.status, email.transaction_id = "enriched", tx.id
        return
    from app.ingest import llm_enabled  # ingest imports this module; avoid the cycle at import time

    top_up = _top_up_move(session, email, p.direction)
    if top_up is not None:
        wallet_id, target = top_up
        tx = Transaction(wallet_id=wallet_id, direction="out", amount_idr=amount, counterparty=f"Top Up {target}",
                         kind="transfer", occurred_at=email.received_at, source="gmail")
        session.add(tx)
        session.flush()
        detect_transfer(session, tx)
        email.status, email.transaction_id = "parsed", tx.id
        return
    tx = Transaction(wallet_id=_gmail_wallet_id(session), direction=p.direction, amount_idr=amount,
                     counterparty=p.counterparty, kind="spending" if p.direction == "out" else "income",
                     occurred_at=email.received_at, source="gmail")
    session.add(tx)
    session.flush()
    categorize(session, tx, None, llm_enabled(session))
    email.status, email.transaction_id = "parsed", tx.id
    if not p.clear and tx.kind in ("spending", "income") and tx.category_source not in ("user", "keyword"):
        session.add(InboxPrompt(transaction_id=tx.id))


_TOP_UP_SUBJECT = re.compile(r"top ?up\s+(\w+)", re.IGNORECASE)


def _top_up_move(session: Session, email: RawEmail, direction: str) -> tuple[int, str] | None:
    """BRI's "Top Up ShopeePay Berhasil": money left the sender's wallet (BRImo) for another own wallet."""
    m = _TOP_UP_SUBJECT.search(email.subject or "")
    source = _sender_wallet(email.sender)
    target = target_wallet(m.group(0)) if m else None
    if direction != "out" or source is None or target is None or source == target:
        return None
    wid = session.scalar(select(Wallet.id).where(Wallet.name == source))
    return (wid, target) if wid is not None else None


def find_gmail_twin(session: Session, wallet_name: str, direction: str, amount: int, counterparty: str | None,
                    at) -> Transaction | None:
    """A Gmail-only row the phone notification describes (the phone was late); spec §7 anti double counting."""
    gid = session.scalar(select(Wallet.id).where(Wallet.name == GMAIL_WALLET))
    own = session.scalar(select(Wallet.id).where(Wallet.name == wallet_name))  # a bank receipt already filed there
    rows = session.scalars(select(Transaction).where(
        Transaction.source == "gmail", Transaction.wallet_id.in_([w for w in (gid, own) if w is not None]),
        Transaction.direction == direction,
        Transaction.amount_idr == amount, *_near(at))).all()
    for tx in sorted(rows, key=lambda t: abs(t.occurred_at - at)):
        emails = session.scalars(select(RawEmail).where(RawEmail.transaction_id == tx.id))
        if any(_compatible(e, tx.counterparty, wallet_name, counterparty) for e in emails):
            return tx
    return None
