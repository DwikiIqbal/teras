from datetime import date, datetime, timezone
from uuid import uuid4

from sqlalchemy import BigInteger, Boolean, Date, ForeignKey, String, Text, UniqueConstraint, select
from sqlalchemy.orm import DeclarativeBase, Mapped, Session, mapped_column

from app.db import UTCDateTime

WALLETS = [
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
]

CATEGORIES = [
    ("Makan", "orange/main", "makan"),
    ("Kebutuhan", "orange/peach", "belanja"),
    ("Elektronik", "gray/sand", "elektronik"),
    ("Transport", "gray/stone", "transport"),
    ("Hiburan", "gray/charcoal", "hiburan"),
    ("Kuliah", "orange/deep", "kuliah"),
    ("Langganan", "gray/stone", "langganan"),
    ("Lainnya", "gray/charcoal", "lainnya"),
]
# Money in has its own categories (Plan 2c). Kept out of CATEGORIES: old migrations import that list.
INCOME_CATEGORIES = [
    ("Gaji", "orange/main", "gaji"),
    ("Kiriman", "orange/peach", "kiriman"),
    ("Penjualan", "gray/stone", "penjualan"),
    ("Pemasukan lain", "gray/charcoal", "pemasukan"),
]


def utcnow() -> datetime:
    return datetime.now(timezone.utc)


def new_uuid() -> str:
    return str(uuid4())


class Base(DeclarativeBase):
    pass


class RawNotification(Base):
    __tablename__ = "raw_notification"
    __table_args__ = (UniqueConstraint("package", "notification_key", "posted_at", name="uq_raw_identity"),)

    id: Mapped[int] = mapped_column(primary_key=True)
    package: Mapped[str] = mapped_column(String(255))
    notification_key: Mapped[str] = mapped_column(String(512))
    title: Mapped[str] = mapped_column(Text, default="")
    text: Mapped[str] = mapped_column(Text, default="")
    big_text: Mapped[str | None] = mapped_column(Text, nullable=True)
    posted_at: Mapped[datetime] = mapped_column(UTCDateTime())
    received_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=utcnow)
    status: Mapped[str] = mapped_column(String(32), default="needs_review")
    transaction_id: Mapped[int | None] = mapped_column(nullable=True)
    user_note: Mapped[str | None] = mapped_column(Text, nullable=True)
    # Quick-card choice (spec 2026-12-12 §5); the owner's word beats the parser.
    user_kind: Mapped[str | None] = mapped_column(String(16), nullable=True)
    user_category: Mapped[str | None] = mapped_column(String(64), nullable=True)
    user_target_wallet: Mapped[str | None] = mapped_column(String(64), nullable=True)
    user_amount_idr: Mapped[int | None] = mapped_column(BigInteger, nullable=True)
    # Gemini triage of unparsed notifications: null | info | ragu | transaction.
    triage: Mapped[str | None] = mapped_column(String(16), nullable=True)
    triage_tries: Mapped[int] = mapped_column(default=0, server_default="0")
    triaged_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)


class Wallet(Base):
    __tablename__ = "wallet"

    id: Mapped[int] = mapped_column(primary_key=True)
    name: Mapped[str] = mapped_column(String(64), unique=True)
    kind: Mapped[str] = mapped_column(String(32))


class Category(Base):
    __tablename__ = "category"

    id: Mapped[int] = mapped_column(primary_key=True)
    name: Mapped[str] = mapped_column(String(64), unique=True)
    colour_token: Mapped[str] = mapped_column(String(64))
    icon: Mapped[str] = mapped_column(String(64))
    kind: Mapped[str] = mapped_column(String(16), default="spending")  # spending | income
    created_by: Mapped[str] = mapped_column(String(8), default="system", server_default="system")  # system | user | gemini
    hidden_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)


class TaskSource(Base):
    __tablename__ = "task_source"

    id: Mapped[int] = mapped_column(primary_key=True)
    kind: Mapped[str] = mapped_column(String(16))  # moodle | ical | manual
    name: Mapped[str] = mapped_column(String(64), unique=True)
    base_url: Mapped[str | None] = mapped_column(String(255), nullable=True)
    # Fernet ciphertext of the Moodle token (kind=moodle) or the iCal URL (kind=ical). Never returned by the API.
    secret_encrypted: Mapped[str | None] = mapped_column(Text, nullable=True)
    moodle_userid: Mapped[int | None] = mapped_column(nullable=True)
    last_sync_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    last_manual_sync_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    # Every automatic attempt (success or failure) so a failing site is retried hourly, not every loop.
    last_attempt_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    last_error: Mapped[str | None] = mapped_column(Text, nullable=True)


class Task(Base):
    __tablename__ = "task"
    __table_args__ = (UniqueConstraint("source_id", "external_id", name="uq_task_identity"),)

    id: Mapped[int] = mapped_column(primary_key=True)
    source_id: Mapped[int] = mapped_column(ForeignKey("task_source.id"))
    external_id: Mapped[str | None] = mapped_column(String(128), nullable=True)
    course_name: Mapped[str | None] = mapped_column(String(255), nullable=True)
    title: Mapped[str] = mapped_column(Text)
    type: Mapped[str] = mapped_column(String(16))  # assignment | quiz | manual | other
    due_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    status: Mapped[str] = mapped_column(String(16), default="todo")  # todo | submitted | done | overdue
    url: Mapped[str | None] = mapped_column(Text, nullable=True)
    label: Mapped[str] = mapped_column(String(16), default="Lainnya")  # IFLab | V-Class | Bootcamp | Lab | Lainnya
    submission_status: Mapped[str | None] = mapped_column(String(24), nullable=True)
    grade_text: Mapped[str | None] = mapped_column(String(64), nullable=True)
    description: Mapped[str | None] = mapped_column(Text, nullable=True)
    course_id: Mapped[int | None] = mapped_column(nullable=True)
    completed_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    updated_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=utcnow, onupdate=utcnow)


WALLET_BY_PACKAGE = {
    "id.co.bri.brimo": "BRImo",
    "id.dana": "DANA",
    "com.shopee.id": "ShopeePay",
    "com.shopeepay.id": "ShopeePay",
    "com.jago.digitalBanking": "Jago",
    "com.gojek.gopay": "GoPay",
    "com.gojek.app": "GoPay",
    "com.dev.jakone.mbanking": "JakOne",
    "com.telkom.mwallet": "LinkAja",
    "com.yup.bank.digital.kartu.kredit.debit.pascabayar.pinjaman.investasi": "Yup",
    "com.bibit.bibitid": "Bibit",
    "com.stockbit.android": "Stockbit",
    "com.EmasDigi": "EmasDigi",
}

# Investment accounts: (type when money goes in, type when it comes out). Rows on these wallets never count as
# spending or income; the bank/e-wallet leg paired with them becomes kind="investment" (spec §7).
INVESTMENT_TYPE_BY_WALLET = {
    "Bibit": ("bibit_in", "bibit_out"),
    "Stockbit": ("stockbit_in", "stockbit_out"),
    "EmasDigi": ("emas_in", "emas_out"),
}


class Transaction(Base):
    __tablename__ = "transaction"

    id: Mapped[int] = mapped_column(primary_key=True)
    wallet_id: Mapped[int] = mapped_column(ForeignKey("wallet.id"))
    direction: Mapped[str] = mapped_column(String(8))  # out | in
    amount_idr: Mapped[int] = mapped_column(BigInteger)
    counterparty: Mapped[str | None] = mapped_column(String(255), nullable=True)
    category_id: Mapped[int | None] = mapped_column(ForeignKey("category.id"), nullable=True)
    # user | keyword | llm | default | pending_llm
    category_source: Mapped[str | None] = mapped_column(String(16), nullable=True)
    kind: Mapped[str] = mapped_column(String(16))  # spending | income | transfer | investment
    # reptile_capital | reptile_profit | bibit_in | bibit_out | stockbit_in | stockbit_out | emas_in | emas_out
    investment_type: Mapped[str | None] = mapped_column(String(32), nullable=True)
    goal_id: Mapped[int | None] = mapped_column(ForeignKey("goal.id"), nullable=True)
    occurred_at: Mapped[datetime] = mapped_column(UTCDateTime(), index=True)
    source: Mapped[str] = mapped_column(String(16))  # notification | manual | money_manager
    note: Mapped[str | None] = mapped_column(Text, nullable=True)
    transfer_pair_id: Mapped[int | None] = mapped_column(nullable=True)
    confirmed: Mapped[bool] = mapped_column(Boolean, default=False)  # owner saved it on the quick card
    llm_tries: Mapped[int] = mapped_column(default=0)  # failed Gemini attempts (retry order + give-up)
    prev_category_id: Mapped[int | None] = mapped_column(ForeignKey("category.id"), nullable=True)
    # "mm:<uid>" for rows imported from Money Manager, so a re-import never adds them twice.
    external_id: Mapped[str | None] = mapped_column(String(80), unique=True, nullable=True)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=utcnow)


class MerchantRule(Base):
    __tablename__ = "merchant_rule"

    id: Mapped[int] = mapped_column(primary_key=True)
    counterparty_norm: Mapped[str] = mapped_column(String(255), unique=True)
    category_id: Mapped[int | None] = mapped_column(ForeignKey("category.id"), nullable=True)
    kind: Mapped[str | None] = mapped_column(String(16), nullable=True)
    investment_type: Mapped[str | None] = mapped_column(String(32), nullable=True)
    created_by: Mapped[str] = mapped_column(String(8))  # user | llm
    hits: Mapped[int] = mapped_column(default=0)


class NoteRule(Base):
    """A note phrase the owner (or Gemini) tied to a category; checked right after the owner's merchant rule."""
    __tablename__ = "note_rule"
    __table_args__ = (UniqueConstraint("phrase", "kind", name="uq_note_rule_phrase_kind"),)

    id: Mapped[int] = mapped_column(primary_key=True)
    phrase: Mapped[str] = mapped_column(String(120))
    kind: Mapped[str] = mapped_column(String(16))  # spending | income
    category_id: Mapped[int] = mapped_column(ForeignKey("category.id"))
    created_by: Mapped[str] = mapped_column(String(8))  # user | gemini
    hits: Mapped[int] = mapped_column(default=0, server_default="0")
    last_used_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)


class Goal(Base):
    __tablename__ = "goal"

    id: Mapped[int] = mapped_column(primary_key=True)
    type: Mapped[str] = mapped_column(String(8))  # saving | limit
    name: Mapped[str] = mapped_column(String(128))
    target_idr: Mapped[int] = mapped_column(BigInteger)
    category_id: Mapped[int | None] = mapped_column(ForeignKey("category.id"), nullable=True)
    deadline: Mapped[date | None] = mapped_column(Date, nullable=True)
    archived: Mapped[bool] = mapped_column(Boolean, default=False)


class GoalContribution(Base):
    __tablename__ = "goal_contribution"

    id: Mapped[int] = mapped_column(primary_key=True)
    goal_id: Mapped[int] = mapped_column(ForeignKey("goal.id"))
    amount_idr: Mapped[int] = mapped_column(BigInteger)
    date: Mapped[date] = mapped_column(Date)
    note: Mapped[str | None] = mapped_column(Text, nullable=True)
    transaction_id: Mapped[int | None] = mapped_column(ForeignKey("transaction.id"), nullable=True)


class BibitSnapshot(Base):
    __tablename__ = "bibit_snapshot"

    id: Mapped[int] = mapped_column(primary_key=True)
    date: Mapped[date] = mapped_column(Date)
    balance_idr: Mapped[int] = mapped_column(BigInteger)


class ReptileEntry(Base):
    __tablename__ = "reptile_entry"

    id: Mapped[int] = mapped_column(primary_key=True)
    date: Mapped[date] = mapped_column(Date)
    type: Mapped[str] = mapped_column(String(16))  # stock_value | cash_capital | cash_profit
    amount_idr: Mapped[int] = mapped_column(BigInteger)
    note: Mapped[str | None] = mapped_column(Text, nullable=True)


class Asset(Base):
    """An account balance from the owner's Money Manager backup (manual bookkeeping, replaced on each import)."""
    __tablename__ = "asset"

    id: Mapped[int] = mapped_column(primary_key=True)
    external_id: Mapped[str] = mapped_column(String(80), unique=True)
    name: Mapped[str] = mapped_column(String(128))
    group_name: Mapped[str] = mapped_column(String(64))
    balance_idr: Mapped[int] = mapped_column(BigInteger)
    order_seq: Mapped[int] = mapped_column(default=0)
    as_of: Mapped[datetime] = mapped_column(UTCDateTime())


SYSTEM_SCAN_FOLDERS = [
    ("Tugas", "tugas"),
    ("Berkas", "berkas"),
    ("Pribadi", "pribadi"),
    ("Lainnya", "lainnya"),
]


class ScanFolder(Base):
    """Hierarchical folder for scanned documents (max depth 5; PDFs stay flat by ID on disk)."""
    __tablename__ = "scan_folder"
    __table_args__ = (UniqueConstraint("parent_id", "slug", name="uq_scan_folder_parent_slug"),)

    id: Mapped[int] = mapped_column(primary_key=True)
    name: Mapped[str] = mapped_column(String(80))
    slug: Mapped[str] = mapped_column(String(80))
    parent_id: Mapped[int | None] = mapped_column(
        ForeignKey("scan_folder.id", ondelete="CASCADE"), nullable=True, index=True
    )
    path: Mapped[str] = mapped_column(String(512), unique=True)
    is_system: Mapped[bool] = mapped_column(Boolean, default=False)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=utcnow)


class ScanDoc(Base):
    """A scanned document: PDF + first-page thumbnail stored on disk as <id>.pdf / <id>.jpg in PP_SCAN_DIR."""
    __tablename__ = "scan_doc"

    id: Mapped[int] = mapped_column(primary_key=True)
    client_id: Mapped[str] = mapped_column(String(64), unique=True)
    folder: Mapped[str] = mapped_column(String(512), index=True)
    folder_id: Mapped[int | None] = mapped_column(ForeignKey("scan_folder.id", ondelete="SET NULL"), nullable=True)
    title: Mapped[str] = mapped_column(String(200))
    pages: Mapped[int] = mapped_column(default=1)
    size_bytes: Mapped[int] = mapped_column(BigInteger)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=utcnow)


class RawEmail(Base):
    """One receipt email from the Gmail label (spec §7). Bodies are trimmed; nothing here is ever logged."""
    __tablename__ = "raw_email"

    id: Mapped[int] = mapped_column(primary_key=True)
    imap_uid: Mapped[int] = mapped_column()
    message_id: Mapped[str] = mapped_column(String(512), unique=True)
    sender: Mapped[str] = mapped_column(String(320))
    subject: Mapped[str] = mapped_column(String(500))
    received_at: Mapped[datetime] = mapped_column(UTCDateTime(), index=True)
    text_body: Mapped[str] = mapped_column(Text)
    html_excerpt: Mapped[str | None] = mapped_column(Text, nullable=True)
    original_currency: Mapped[str | None] = mapped_column(String(8), nullable=True)
    original_amount_minor: Mapped[int | None] = mapped_column(BigInteger, nullable=True)
    # received | parsed | enriched | ignored | needs_review | duplicate
    status: Mapped[str] = mapped_column(String(32), default="received")
    transaction_id: Mapped[int | None] = mapped_column(nullable=True)


class ImapCursor(Base):
    __tablename__ = "imap_cursor"

    label: Mapped[str] = mapped_column(String(255), primary_key=True)
    uid_validity: Mapped[int] = mapped_column(BigInteger)
    last_uid: Mapped[int] = mapped_column(BigInteger)


class InboxPrompt(Base):
    """A Gmail-only transaction the phone should ask a note for (Direct Reply via inbox poll)."""
    __tablename__ = "inbox_prompt"

    id: Mapped[int] = mapped_column(primary_key=True)
    transaction_id: Mapped[int] = mapped_column(ForeignKey("transaction.id"))
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=utcnow)
    done_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)


class AppSetting(Base):
    """One row (id=1) of owner settings changed from the app."""
    __tablename__ = "app_setting"

    id: Mapped[int] = mapped_column(primary_key=True)
    llm_enabled: Mapped[bool] = mapped_column(Boolean, default=True)
    budget_monthly_idr: Mapped[int | None] = mapped_column(BigInteger, nullable=True)


class AgentConfirmation(Base):
    """High-impact Hermes action queued for Approve/Tolak on the phone."""
    __tablename__ = "agent_confirmation"

    id: Mapped[int] = mapped_column(primary_key=True)
    action: Mapped[str] = mapped_column(String(40))
    params_json: Mapped[str] = mapped_column(Text)
    summary: Mapped[str] = mapped_column(String(300))
    status: Mapped[str] = mapped_column(String(16), default="pending")
    result: Mapped[str | None] = mapped_column(Text, nullable=True)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=utcnow)
    decided_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)


class HermesAttachment(Base):
    """Uploaded document/image stored for Hermes to read via scoped MCP tools."""
    __tablename__ = "hermes_attachment"

    id: Mapped[int] = mapped_column(primary_key=True)
    filename: Mapped[str] = mapped_column(String(255))
    content_type: Mapped[str] = mapped_column(String(128))
    size_bytes: Mapped[int] = mapped_column(BigInteger)
    storage_name: Mapped[str] = mapped_column(String(128))
    extracted_text: Mapped[str] = mapped_column(Text, default="")
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=utcnow)


class HermesSession(Base):
    """A conversation thread in the Hermes assistant."""
    __tablename__ = "hermes_session"

    id: Mapped[int] = mapped_column(primary_key=True)
    title: Mapped[str] = mapped_column(String(120), default="Obrolan baru")
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=utcnow)
    updated_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=utcnow, onupdate=utcnow)


class HermesMessage(Base):
    """One message in the Hermes chat thread (user, assistant, or system status)."""
    __tablename__ = "hermes_message"

    id: Mapped[int] = mapped_column(primary_key=True)
    role: Mapped[str] = mapped_column(String(16))
    kind: Mapped[str] = mapped_column(String(20), default="text")
    content: Mapped[str] = mapped_column(Text)
    status: Mapped[str] = mapped_column(String(16), default="done")
    confirmation_id: Mapped[int | None] = mapped_column(ForeignKey("agent_confirmation.id"), nullable=True)
    attachment_id: Mapped[int | None] = mapped_column(ForeignKey("hermes_attachment.id"), nullable=True)
    session_id: Mapped[int | None] = mapped_column(
        ForeignKey("hermes_session.id", ondelete="CASCADE"), nullable=True
    )
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=utcnow)


class AgentEvent(Base):
    """Proactive briefing or alert pushed by Hermes for the phone inbox poll."""
    __tablename__ = "agent_event"

    id: Mapped[int] = mapped_column(primary_key=True)
    title: Mapped[str] = mapped_column(String(120))
    body: Mapped[str] = mapped_column(Text)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=utcnow)
    done_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    undo_category_id: Mapped[int | None] = mapped_column(ForeignKey("category.id"), nullable=True)


class ServiceHeartbeat(Base):
    """Last ok/error timestamp per worker loop step (no error message text stored)."""
    __tablename__ = "service_heartbeat"

    name: Mapped[str] = mapped_column(String(40), primary_key=True)
    last_ok_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    last_error_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    last_error: Mapped[str | None] = mapped_column(String(200), nullable=True)


class KeepNote(Base):
    """Cached Google Keep note or checklist with two-way dirty tracking (Plan 5)."""
    __tablename__ = "keep_note"

    id: Mapped[int] = mapped_column(primary_key=True)
    keep_id: Mapped[str | None] = mapped_column(String(128), unique=True, nullable=True)
    title: Mapped[str] = mapped_column(String(500), default="")
    body: Mapped[str] = mapped_column(Text, default="")
    list_items_json: Mapped[str | None] = mapped_column(Text, nullable=True)
    color: Mapped[str] = mapped_column(String(32), default="DEFAULT")
    pinned: Mapped[bool] = mapped_column(Boolean, default=False)
    archived: Mapped[bool] = mapped_column(Boolean, default=False)
    labels_json: Mapped[str] = mapped_column(Text, default="[]")
    has_attachments: Mapped[bool] = mapped_column(Boolean, default=False)
    updated_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=utcnow, onupdate=utcnow)
    dirty: Mapped[bool] = mapped_column(Boolean, default=False)
    deleted: Mapped[bool] = mapped_column(Boolean, default=False)


class UiPreference(Base):
    """Singleton row (id=1) storing owner UI customization JSON (Plan 5)."""
    __tablename__ = "ui_preference"

    id: Mapped[int] = mapped_column(primary_key=True)
    payload_json: Mapped[str] = mapped_column(Text, default="{}")
    updated_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=utcnow, onupdate=utcnow)


class AgentCronJob(Base):
    __tablename__ = "agent_cron_job"
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=new_uuid)
    name: Mapped[str] = mapped_column(String(120))
    cron_expr: Mapped[str] = mapped_column(String(64))
    timezone: Mapped[str] = mapped_column(String(64), default="Asia/Jakarta")
    prompt: Mapped[str] = mapped_column(Text)
    model: Mapped[str] = mapped_column(String(64), default="gemini-4-neon-high")
    enabled: Mapped[bool] = mapped_column(Boolean, default=True)
    approval_policy: Mapped[str] = mapped_column(String(32), default="safe_only")
    last_run_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)
    last_status: Mapped[str | None] = mapped_column(String(32), nullable=True)
    next_run_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)


class AgentSession(Base):
    __tablename__ = "agent_session"
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=new_uuid)
    agy_conversation_id: Mapped[str | None] = mapped_column(String(128), nullable=True)
    kind: Mapped[str] = mapped_column(String(16), default="chat")
    cron_job_id: Mapped[str | None] = mapped_column(
        String(36), ForeignKey("agent_cron_job.id", ondelete="SET NULL"), nullable=True
    )
    title: Mapped[str] = mapped_column(String(200), default="New Chat")
    status: Mapped[str] = mapped_column(String(32), default="idle")
    model: Mapped[str] = mapped_column(String(64), default="gemini-4-neon-high")
    mode: Mapped[str] = mapped_column(String(16), default="hybrid")
    approved_tools_json: Mapped[str] = mapped_column(Text, default="[]")
    pinned: Mapped[bool] = mapped_column(Boolean, default=False)
    archived: Mapped[bool] = mapped_column(Boolean, default=False)
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=utcnow)
    updated_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=utcnow)


class AgentMessage(Base):
    __tablename__ = "agent_message"
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=new_uuid)
    session_id: Mapped[str] = mapped_column(String(36), ForeignKey("agent_session.id", ondelete="CASCADE"))
    role: Mapped[str] = mapped_column(String(16))
    content: Mapped[str] = mapped_column(Text, default="")
    thoughts_json: Mapped[str] = mapped_column(Text, default="[]")
    tool_calls_json: Mapped[str] = mapped_column(Text, default="[]")
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=utcnow)


class AgentApproval(Base):
    __tablename__ = "agent_approval"
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=new_uuid)
    session_id: Mapped[str] = mapped_column(String(36), ForeignKey("agent_session.id", ondelete="CASCADE"))
    tool_name: Mapped[str] = mapped_column(String(128))
    tool_args_json: Mapped[str] = mapped_column(Text, default="{}")
    summary: Mapped[str] = mapped_column(Text, default="")
    risk_level: Mapped[str] = mapped_column(String(16))
    status: Mapped[str] = mapped_column(String(32), default="pending")
    expires_at: Mapped[datetime] = mapped_column(UTCDateTime())
    created_at: Mapped[datetime] = mapped_column(UTCDateTime(), default=utcnow)
    resolved_at: Mapped[datetime | None] = mapped_column(UTCDateTime(), nullable=True)


def seed_reference_data(session: Session) -> None:
    have_w = set(session.scalars(select(Wallet.name)))
    for name, kind in WALLETS:
        if name not in have_w:
            session.add(Wallet(name=name, kind=kind))
    have_c = set(session.scalars(select(Category.name)))
    for name, colour, icon in CATEGORIES:
        if name not in have_c:
            session.add(Category(name=name, colour_token=colour, icon=icon, kind="spending"))
    for name, colour, icon in INCOME_CATEGORIES:
        if name not in have_c:
            session.add(Category(name=name, colour_token=colour, icon=icon, kind="income"))
    if session.scalar(select(TaskSource.id).where(TaskSource.name == "Manual")) is None:
        session.add(TaskSource(kind="manual", name="Manual"))
    have_sf = set(session.scalars(select(ScanFolder.path)))
    for name, slug in SYSTEM_SCAN_FOLDERS:
        if slug not in have_sf:
            session.add(ScanFolder(name=name, slug=slug, parent_id=None, path=slug, is_system=True))
    if session.scalar(select(HermesSession.id).limit(1)) is None:
        session.add(HermesSession(title="Obrolan Utama"))
    session.commit()
