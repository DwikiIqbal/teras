"""Deterministic execution of Approve/Tolak confirmations queued by Hermes."""
import json

from fastapi import HTTPException
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.categorize.rules import normalize_counterparty
from app.models import (
    AgentConfirmation,
    Category,
    Goal,
    GoalContribution,
    HermesMessage,
    KeepNote,
    ScanFolder,
    Task,
    Transaction,
    utcnow,
)
from app.money import format_rupiah
from app.routers.scans import delete_folder_row
from app.routers.transactions import _plain_kind, _user_rule, remove_transaction


def _execute(session: Session, action: str, params: dict) -> str:
    if action == "delete_transaction":
        tx = session.get(Transaction, params.get("transaction_id"))
        if tx is None:
            raise ValueError("Transaksi sudah tidak ada")
        remove_transaction(session, tx)
        return "Transaksi dihapus"

    if action == "delete_task":
        t = session.get(Task, params.get("task_id"))
        if t is None:
            raise ValueError("Tugas sudah tidak ada")
        if t.type != "manual":
            raise ValueError("Hanya tugas manual yang bisa dihapus")
        session.delete(t)
        return "Tugas dihapus"

    if action == "delete_goal":
        g = session.get(Goal, params.get("goal_id"))
        if g is None:
            raise ValueError("Target sudah tidak ada")
        for c in session.scalars(select(GoalContribution).where(GoalContribution.goal_id == g.id)):
            session.delete(c)
        for tx in session.scalars(select(Transaction).where(Transaction.goal_id == g.id)):
            tx.goal_id = None
            tx.kind = _plain_kind(tx)
        session.delete(g)
        return "Target dihapus"

    if action == "set_goal_target":
        g = session.get(Goal, params.get("goal_id"))
        target_idr = int(params.get("target_idr") or 0)
        if g is None:
            raise ValueError("Target sudah tidak ada")
        if target_idr <= 0:
            raise ValueError("Target harus lebih dari 0")
        g.target_idr = target_idr
        return f"Target diubah menjadi {format_rupiah(target_idr)}"

    if action == "recategorize_merchant":
        cat_name = params.get("category")
        counterparty = params.get("counterparty") or ""
        cat = session.scalar(select(Category).where(Category.name == cat_name))
        if cat is None:
            raise ValueError("Kategori tidak dikenal")
        norm = normalize_counterparty(counterparty)
        if not norm:
            raise ValueError("Nama merchant tidak valid")
        rule = _user_rule(session, norm)
        rule.category_id, rule.kind, rule.investment_type = cat.id, None, None
        changed = 0
        for tx in session.scalars(select(Transaction).where(Transaction.kind == cat.kind)):
            if normalize_counterparty(tx.counterparty) == norm:
                tx.category_id, tx.category_source = cat.id, "user"
                changed += 1
        return f"{changed} transaksi diubah ke {cat.name}"

    if action == "delete_folder":
        folder = session.get(ScanFolder, params.get("folder_id"))
        if folder is None and params.get("folder_path"):
            folder = session.scalar(select(ScanFolder).where(ScanFolder.path == params["folder_path"]))
        if folder is None:
            raise ValueError("Folder sudah tidak ada")
        if folder.is_system:
            raise ValueError("Folder sistem tidak bisa dihapus")
        move_to = params.get("move_docs_to")
        if not move_to:
            parent = session.get(ScanFolder, folder.parent_id) if folder.parent_id is not None else None
            move_to = parent.path if parent is not None else "lainnya"
        folder_path = folder.path
        try:
            moved = delete_folder_row(session, folder, move_docs_to=move_to)
        except HTTPException as exc:
            raise ValueError(str(exc.detail)) from None
        return f'Folder "{folder_path}" dihapus ({moved} dokumen dipindahkan ke "{move_to}")'

    if action == "delete_note":
        note = session.get(KeepNote, params.get("note_id"))
        if note is None or note.deleted:
            raise ValueError("Catatan sudah tidak ada")
        note.deleted = True
        note.dirty = True
        note.updated_at = utcnow()
        return "Catatan dihapus"

    raise ValueError(f"Aksi tidak dikenal: {action}")


def decide(session: Session, confirmation_id: int, approve: bool) -> AgentConfirmation:
    """Approve or reject one pending confirmation idempotently inside one transaction."""
    conf = session.get(AgentConfirmation, confirmation_id)
    if conf is None:
        raise LookupError("Konfirmasi tidak ditemukan")
    if conf.status != "pending":
        return conf

    orig_session_id = session.scalar(
        select(HermesMessage.session_id)
        .where(HermesMessage.confirmation_id == conf.id, HermesMessage.session_id.is_not(None))
        .limit(1)
    )

    if not approve:
        conf.status = "rejected"
        conf.decided_at = utcnow()
        conf.result = "Ditolak"
        session.add(
            HermesMessage(
                role="system",
                kind="status",
                content=f"Ditolak: {conf.summary}",
                status="done",
                confirmation_id=conf.id,
                session_id=orig_session_id,
            )
        )
        session.commit()
        return conf

    try:
        params = json.loads(conf.params_json)
        result_text = _execute(session, conf.action, params)
    except ValueError as exc:
        conf.status = "failed"
        conf.decided_at = utcnow()
        conf.result = str(exc)
        session.add(
            HermesMessage(
                role="system",
                kind="status",
                content=f"Gagal: {exc}",
                status="done",
                confirmation_id=conf.id,
                session_id=orig_session_id,
            )
        )
        session.commit()
        return conf

    conf.status = "approved"
    conf.decided_at = utcnow()
    conf.result = result_text
    session.add(
        HermesMessage(
            role="system",
            kind="status",
            content=f"Disetujui: {conf.summary}",
            status="done",
            confirmation_id=conf.id,
            session_id=orig_session_id,
        )
    )
    session.commit()
    return conf
