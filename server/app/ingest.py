"""Raw notification → transaction (spec §6.7): parse, dedup, create, then transfer/category hooks."""
import logging
from collections.abc import Iterator
from contextlib import contextmanager
from datetime import timedelta

import httpx
from sqlalchemy import exists, func, select
from sqlalchemy.orm import Session

from app.categorize.notes import learn_from_owner
from app.assets import live_assets, set_balance
from app.categorize import LlmCategorizer, categorize
from pydantic import ValidationError

from app.config import Settings, get_settings
from app.categorize.rules import normalize_counterparty
from app.models import WALLET_BY_PACKAGE, AppSetting, Category, MerchantRule, RawNotification, Transaction, Wallet
from app.categorize.service import requeue_for_note
from app.email.match import attach_waiting_foreign, close_prompts, find_gmail_twin
from app.parsers import parse_notification
from app.parsers.common import ParseResult
from app.transfers import FEE_MAX, LEG_PREFIX, PAIR_WINDOW, create_incoming_leg, detect_transfer, unpair

log = logging.getLogger(__name__)

DEDUP_WINDOW = timedelta(minutes=3)
KIND_BY_DIRECTION = {"out": "spending", "in": "income"}
CALIBRATABLE_WALLETS = {"ShopeePay", "DANA", "GoPay", "LinkAja", "Jago", "JakOne", "BRImo", "Yup"}


def _wallet_id(session: Session, package: str) -> int | None:
    name = WALLET_BY_PACKAGE.get(package)
    if name is None:
        return None
    return session.scalar(select(Wallet.id).where(Wallet.name == name))


def _find_duplicate(session: Session, wallet_id: int, direction: str, amount: int, counterparty: str | None,
                    at) -> Transaction | None:
    q = select(Transaction).where(
        Transaction.wallet_id == wallet_id,
        Transaction.direction == direction,
        Transaction.amount_idr == amount,
        Transaction.source == "notification",
        Transaction.occurred_at >= at - DEDUP_WINDOW,
        Transaction.occurred_at <= at + DEDUP_WINDOW,
    )
    if counterparty is None:
        q = q.where(Transaction.counterparty.is_(None))
    else:
        q = q.where(func.lower(Transaction.counterparty) == counterparty.lower())
    return session.scalar(q.order_by(Transaction.id).limit(1))


@contextmanager
def llm_categorizer() -> Iterator[LlmCategorizer | None]:
    """Gemini client when a key is configured; None otherwise (unknown merchants then wait as pending_llm)."""
    settings = _settings()
    if settings is None or not settings.gemini_api_key:
        yield None
        return
    with httpx.Client(follow_redirects=False) as client:
        yield LlmCategorizer(settings.gemini_api_key, client)


def _settings() -> Settings | None:
    try:
        return get_settings()
    except ValidationError:  # unconfigured environment (tests): no Gemini, defaults apply
        return None


def llm_enabled(session: Session) -> bool:
    """Owner toggle in the app (app_setting row) wins; otherwise PP_LLM_ENABLED (default true)."""
    row = session.get(AppSetting, 1)
    if row is not None:
        return row.llm_enabled
    s = _settings()
    return True if s is None else s.llm_enabled


def after_create(session: Session, tx: Transaction, llm: LlmCategorizer | None = None) -> None:
    """Transfer pairing, then categorisation."""
    detect_transfer(session, tx)
    categorize(session, tx, llm, llm_enabled(session))


def _calibrate_balance(session: Session, wallet_id: int, wallet_name: str, tx: Transaction,
                       balance_after_idr: int) -> None:
    if wallet_name not in CALIBRATABLE_WALLETS:
        return
    max_at = session.scalar(select(func.max(Transaction.occurred_at)).where(Transaction.wallet_id == wallet_id))
    if max_at is not None and tx.occurred_at < max_at:
        return
    item = next(
        (i for i in live_assets(session, tx.occurred_at)["items"]
         if i["wallet"] == wallet_name and not i["needs_opening"]),
        None,
    )
    if item is None or item["balance_idr"] == balance_after_idr:
        return
    set_balance(session, item["name"], balance_after_idr, tx.occurred_at)


def apply_note(session: Session, raw: RawNotification) -> None:
    """Copy a Direct Reply note to its transaction; Gemini re-asks with it unless the owner or a keyword decided."""
    if raw.transaction_id is None:
        return
    tx = session.get(Transaction, raw.transaction_id)
    if tx is None:
        return
    tx.note = raw.user_note
    requeue_for_note(tx)
    close_prompts(session, tx.id)


def ingest_raw(session: Session, raw: RawNotification, llm: LlmCategorizer | None = None, *,
               result: ParseResult | None = None) -> Transaction | None:
    if result is None:
        result = parse_notification(raw.package, raw.title, raw.text, raw.big_text)
    if result.status != "parsed":
        raw.status = result.status
        return None
    wallet_id = _wallet_id(session, raw.package)
    if wallet_id is None or result.direction is None or result.amount_idr is None:
        raw.status = "needs_review"
        return None
    session.flush()  # earlier transactions in this batch must be visible to the dedup query
    dup = _find_duplicate(session, wallet_id, result.direction, result.amount_idr, result.counterparty, raw.posted_at)
    if dup is None:
        dup = session.scalar(select(Transaction).where(  # the leg we created when the sender's app notified first
            Transaction.external_id.like(f"{LEG_PREFIX}%"), Transaction.wallet_id == wallet_id,
            Transaction.direction == result.direction,
            # a leg added by hand carries the other side's amount: the debit is up to the fee above the credit
            Transaction.amount_idr >= result.amount_idr - (FEE_MAX if result.direction == "out" else 0),
            Transaction.amount_idr <= result.amount_idr + (FEE_MAX if result.direction == "in" else 0),
            Transaction.occurred_at >= raw.posted_at - PAIR_WINDOW,
            Transaction.occurred_at <= raw.posted_at + PAIR_WINDOW,
            ~exists().where(RawNotification.transaction_id == Transaction.id),  # a leg absorbs one real credit
        ).order_by(Transaction.id).limit(1))
    if dup is not None:
        if (dup.external_id or "").startswith(LEG_PREFIX):
            dup.amount_idr = result.amount_idr  # what really arrived (a top-up's credit is net of the fee)
        raw.status, raw.transaction_id = "duplicate", dup.id
        return None
    wallet_name = session.get(Wallet, wallet_id).name
    twin = find_gmail_twin(session, wallet_name, result.direction, result.amount_idr, result.counterparty,
                           raw.posted_at)
    if twin is not None:
        # The receipt email came first; the payment now gets its real wallet, still counted once.
        twin.wallet_id = wallet_id
        if (raw.user_note or "").strip():
            twin.note = f"{twin.note} · {raw.user_note}" if twin.note else raw.user_note
            requeue_for_note(twin)
        close_prompts(session, twin.id)  # the phone's own Direct Reply already asked
        raw.status, raw.transaction_id = "duplicate", twin.id
        return None
    tx = Transaction(wallet_id=wallet_id, direction=result.direction, amount_idr=result.amount_idr,
                     counterparty=result.counterparty, kind=KIND_BY_DIRECTION[result.direction],
                     occurred_at=raw.posted_at, source="notification", note=raw.user_note)
    session.add(tx)
    session.flush()
    raw.status, raw.transaction_id = "parsed", tx.id
    attach_waiting_foreign(session, tx)
    after_create(session, tx, llm)
    if raw.user_kind:
        apply_choice(session, raw)
    if result.balance_after_idr is not None:
        _calibrate_balance(session, wallet_id, wallet_name, tx, result.balance_after_idr)
    return tx


def close_twins(session: Session, raw: RawNotification) -> None:
    """The same event shown by two apps (Shopee and ShopeePay) waits twice in Perlu cek: once one copy becomes a
    transaction, the other copy points at it instead of asking again."""
    if raw.transaction_id is None:
        return
    body = raw.big_text or raw.text
    wallet = WALLET_BY_PACKAGE.get(raw.package)
    for other in session.scalars(select(RawNotification).where(
            RawNotification.id != raw.id, RawNotification.status == "needs_review",
            RawNotification.posted_at >= raw.posted_at - DEDUP_WINDOW,
            RawNotification.posted_at <= raw.posted_at + DEDUP_WINDOW)):
        if (other.big_text or other.text) == body and WALLET_BY_PACKAGE.get(other.package) == wallet:
            other.status, other.transaction_id = "duplicate", raw.transaction_id


def _pair_with_target(session: Session, tx: Transaction, target: str) -> None:
    wid = session.scalar(select(Wallet.id).where(Wallet.name == target))
    if wid is None or wid == tx.wallet_id:
        return
    other = session.scalar(select(Transaction).where(
        Transaction.id != tx.id, Transaction.wallet_id == wid,
        Transaction.direction == ("in" if tx.direction == "out" else "out"),
        Transaction.amount_idr <= tx.amount_idr + (FEE_MAX if tx.direction == "in" else 0),
        Transaction.amount_idr >= tx.amount_idr - (FEE_MAX if tx.direction == "out" else 0),
        Transaction.transfer_pair_id.is_(None),
        Transaction.occurred_at >= tx.occurred_at - PAIR_WINDOW,
        Transaction.occurred_at <= tx.occurred_at + PAIR_WINDOW).order_by(Transaction.id).limit(1))
    if other is not None:
        other.kind, other.category_id, other.category_source = "transfer", None, None
        tx.transfer_pair_id, other.transfer_pair_id = other.id, tx.id
    elif tx.direction == "out":
        create_incoming_leg(session, tx, target)


def apply_choice(session: Session, raw: RawNotification) -> Transaction | None:
    """Apply the quick-card choice stored on raw (user_kind, user_category, ...). Idempotent."""
    tx = session.get(Transaction, raw.transaction_id) if raw.transaction_id else None
    created = False
    if tx is None:
        wallet_id = _wallet_id(session, raw.package)
        if raw.user_amount_idr is None or wallet_id is None:
            return None  # only the note is kept; the row stays in Perlu dicek
        direction = "in" if raw.user_kind == "income" else "out"
        tx = Transaction(wallet_id=wallet_id, direction=direction, amount_idr=raw.user_amount_idr,
                         kind=KIND_BY_DIRECTION[direction], occurred_at=raw.posted_at, source="notification")
        session.add(tx)
        session.flush()
        raw.status, raw.transaction_id, created = "parsed_by_user", tx.id, True
        close_twins(session, raw)
    tx.confirmed = True
    if (raw.user_note or "").strip():
        tx.note = raw.user_note
    if raw.user_kind == "transfer":
        tx.kind, tx.category_id, tx.category_source, tx.investment_type = "transfer", None, None, None
        if raw.user_target_wallet and tx.transfer_pair_id is None:
            _pair_with_target(session, tx, raw.user_target_wallet)
    else:
        unpair(session, tx)
        tx.direction = "in" if raw.user_kind == "income" else "out"
        tx.kind = raw.user_kind
        cat = session.scalar(select(Category).where(Category.name == raw.user_category,
                                                    Category.kind == raw.user_kind)) if raw.user_category else None
        if cat is not None:
            tx.category_id, tx.category_source = cat.id, "user"
            learn_from_owner(session, tx)
            norm = normalize_counterparty(tx.counterparty)
            if norm:
                rule = session.scalar(select(MerchantRule).where(MerchantRule.counterparty_norm == norm))
                if rule is None:
                    rule = MerchantRule(counterparty_norm=norm, created_by="user", hits=0)
                    session.add(rule)
                rule.created_by, rule.category_id, rule.kind, rule.investment_type = "user", cat.id, None, None
        elif created or tx.category_id is None:
            categorize(session, tx, None, llm_enabled(session))
    close_prompts(session, tx.id)
    return tx




def ingest_rows(session: Session, rows: list[RawNotification]) -> None:
    """Ingest rows already stored; a parser bug leaves the row in needs_review instead of failing the batch."""
    if not rows:
        return
    # No Gemini here: the phone's upload must not wait on it. Unknown merchants become pending_llm and the
    # sync-loop worker asks Gemini (cli.loop_once → run_retry_llm).
    for row in rows:
        try:
            with session.begin_nested():
                ingest_raw(session, row, None)
        except Exception:
            log.exception("ingest failed for raw %s", row.id)
            row.status = "needs_review"
    session.commit()


def reparse_all(session: Session) -> int:
    """Re-run ingest on rows still waiting for review (after a parser update). Returns how many became parsed."""
    rows = session.scalars(select(RawNotification).where(RawNotification.status == "needs_review")
                           .order_by(RawNotification.posted_at)).all()
    ingest_rows(session, rows)
    return sum(1 for r in rows if r.status == "parsed")
