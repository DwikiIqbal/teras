"""Two-way Google Keep synchronization via gkeepapi with graceful degradation."""
from collections.abc import Callable
from dataclasses import dataclass
from datetime import datetime, timezone
import json
import logging
from typing import Any

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.config import Settings
from app.models import KeepNote, ServiceHeartbeat, utcnow

log = logging.getLogger("app.keep.sync")


@dataclass
class KeepSyncResult:
    ok: bool
    pulled: int = 0
    pushed: int = 0
    error: str | None = None


def _default_client_factory() -> Any:
    import gkeepapi  # lazy import: not installed in local test venv

    return gkeepapi.Keep()


def _record_heartbeat(session: Session, *, ok: bool, error: str | None = None) -> None:
    row = session.get(ServiceHeartbeat, "keep")
    if row is None:
        row = ServiceHeartbeat(name="keep")
        session.add(row)
    now = utcnow()
    if ok:
        row.last_ok_at = now
        row.last_error = None
    else:
        row.last_error_at = now
        row.last_error = (error or "keep_sync_error")[:200]
    session.commit()


def _remote_color(remote: Any) -> str:
    color = getattr(remote, "color", None)
    if color is None:
        return "DEFAULT"
    name = getattr(color, "name", None)
    if isinstance(name, str) and name:
        return name.upper()
    return str(color).upper() or "DEFAULT"


def _remote_labels(remote: Any) -> list[str]:
    labels_obj = getattr(remote, "labels", None)
    if labels_obj is None:
        return []
    raw = labels_obj.all() if hasattr(labels_obj, "all") else labels_obj
    out: list[str] = []
    for item in raw:
        name = getattr(item, "name", item)
        if isinstance(name, str) and name:
            out.append(name)
    return out


def _remote_updated_at(remote: Any) -> datetime:
    ts = getattr(remote, "timestamps", None)
    updated = getattr(ts, "updated", None) if ts is not None else None
    if isinstance(updated, datetime):
        return updated if updated.tzinfo is not None else updated.replace(tzinfo=timezone.utc)
    return utcnow()


def _parse_json_list(raw: str | None) -> list[Any] | None:
    if raw is None:
        return None
    try:
        data = json.loads(raw)
        return data if isinstance(data, list) else None
    except (ValueError, TypeError):
        return None


def _apply_color(remote: Any, color_name: str) -> None:
    if not color_name:
        return
    try:
        import gkeepapi  # type: ignore[import-not-found]

        for member in gkeepapi.node.ColorValue:
            if member.name.upper() == color_name.upper():
                remote.color = member
                return
    except Exception:  # noqa: BLE001 - fallback when gkeepapi is not installed (tests)
        pass
    remote.color = color_name


def _apply_labels(client: Any, remote: Any, desired: list[str]) -> None:
    labels_obj = getattr(remote, "labels", None)
    if labels_obj is None or not hasattr(labels_obj, "add"):
        return
    desired_set = {name.strip() for name in desired if name.strip()}
    current = {getattr(lbl, "name", str(lbl)): lbl for lbl in (labels_obj.all() if hasattr(labels_obj, "all") else [])}
    for name, lbl in current.items():
        if name not in desired_set and hasattr(labels_obj, "remove"):
            labels_obj.remove(lbl)
    for name in desired_set:
        if name not in current:
            lbl = client.findLabel(name) if hasattr(client, "findLabel") else None
            if lbl is None and hasattr(client, "createLabel"):
                lbl = client.createLabel(name)
            if lbl is not None:
                labels_obj.add(lbl)


def _apply_local_to_remote(client: Any, remote: Any, local: KeepNote) -> None:
    remote.title = local.title
    list_items = _parse_json_list(local.list_items_json)
    if list_items is not None and hasattr(remote, "items"):
        for existing in list(remote.items):
            if hasattr(existing, "delete"):
                existing.delete()
        if hasattr(remote, "add"):
            for item in list_items:
                if isinstance(item, dict):
                    remote.add(str(item.get("text", "")), bool(item.get("checked", False)))
    else:
        remote.text = local.body
    remote.pinned = bool(local.pinned)
    remote.archived = bool(local.archived)
    _apply_color(remote, local.color)
    labels = _parse_json_list(local.labels_json) or []
    _apply_labels(client, remote, [str(x) for x in labels])


def _create_remote_from_local(client: Any, local: KeepNote) -> Any:
    list_items = _parse_json_list(local.list_items_json)
    if list_items is not None:
        pairs = [
            (str(item.get("text", "")), bool(item.get("checked", False)))
            for item in list_items
            if isinstance(item, dict)
        ]
        remote = client.createList(local.title, pairs)
    else:
        remote = client.createNote(local.title, local.body)
    remote.pinned = bool(local.pinned)
    remote.archived = bool(local.archived)
    _apply_color(remote, local.color)
    labels = _parse_json_list(local.labels_json) or []
    _apply_labels(client, remote, [str(x) for x in labels])
    return remote


def sync_keep(
    session: Session,
    settings: Settings,
    *,
    client_factory: Callable[[], Any] | None = None,
) -> KeepSyncResult:
    """Two-way sync between local keep_note cache and Google Keep.

    Never raises: any configuration, import, auth, or network failure records
    `keep_sync_error` in ServiceHeartbeat(name="keep") and returns ok=False.
    """
    if not settings.keep_email or not settings.keep_master_token:
        _record_heartbeat(session, ok=False, error="keep_sync_error: not_configured")
        return KeepSyncResult(ok=False, pulled=0, pushed=0, error="keep_sync_error: not_configured")

    factory = client_factory or _default_client_factory
    try:
        client = factory()
        if hasattr(client, "authenticate"):
            client.authenticate(settings.keep_email, settings.keep_master_token)
        else:
            client.resume(settings.keep_email, settings.keep_master_token)
        client.sync()

        pushed = 0
        pushed_keep_ids: set[str] = set()
        dirty_notes = list(session.scalars(select(KeepNote).where(KeepNote.dirty.is_(True))))
        for local in dirty_notes:
            if local.deleted:
                if local.keep_id:
                    remote = client.get(local.keep_id)
                    if remote is not None and hasattr(remote, "delete"):
                        remote.delete()
                    pushed_keep_ids.add(local.keep_id)
                local.dirty = False
                pushed += 1
            elif local.keep_id is None:
                remote = _create_remote_from_local(client, local)
                local.keep_id = str(remote.id)
                local.dirty = False
                pushed_keep_ids.add(local.keep_id)
                pushed += 1
            else:
                remote = client.get(local.keep_id)
                if remote is None:
                    remote = _create_remote_from_local(client, local)
                    local.keep_id = str(remote.id)
                else:
                    _apply_local_to_remote(client, remote, local)
                local.dirty = False
                pushed_keep_ids.add(local.keep_id)
                pushed += 1

        if pushed > 0:
            client.sync()

        pulled = 0
        for remote in client.all():
            rid = str(remote.id)
            if rid in pushed_keep_ids:
                continue
            is_deleted = bool(getattr(remote, "deleted", False) or getattr(remote, "trashed", False))
            local = session.scalar(select(KeepNote).where(KeepNote.keep_id == rid))
            if is_deleted:
                if local is not None and not local.deleted:
                    local.deleted = True
                    local.dirty = False
                    local.updated_at = _remote_updated_at(remote)
                    pulled += 1
                continue

            title = str(getattr(remote, "title", "") or "")
            raw_items = getattr(remote, "items", None)
            if raw_items is not None:
                items = [
                    {"text": str(getattr(it, "text", "")), "checked": bool(getattr(it, "checked", False))}
                    for it in raw_items
                    if not getattr(it, "deleted", False)
                ]
                list_items_json: str | None = json.dumps(items)
                body = ""
            else:
                list_items_json = None
                body = str(getattr(remote, "text", "") or "")

            color = _remote_color(remote)
            pinned = bool(getattr(remote, "pinned", False))
            archived = bool(getattr(remote, "archived", False))
            labels_json = json.dumps(_remote_labels(remote))
            has_attachments = bool(getattr(remote, "blobs", None))
            updated_at = _remote_updated_at(remote)

            if local is None:
                session.add(
                    KeepNote(
                        keep_id=rid,
                        title=title,
                        body=body,
                        list_items_json=list_items_json,
                        color=color,
                        pinned=pinned,
                        archived=archived,
                        labels_json=labels_json,
                        has_attachments=has_attachments,
                        updated_at=updated_at,
                        dirty=False,
                        deleted=False,
                    )
                )
                pulled += 1
            elif not local.dirty:
                local.title = title
                local.body = body
                local.list_items_json = list_items_json
                local.color = color
                local.pinned = pinned
                local.archived = archived
                local.labels_json = labels_json
                local.has_attachments = has_attachments
                local.updated_at = updated_at
                local.deleted = False
                local.dirty = False
                pulled += 1

        session.commit()
        _record_heartbeat(session, ok=True)
        return KeepSyncResult(ok=True, pulled=pulled, pushed=pushed, error=None)
    except Exception as exc:  # noqa: BLE001 - graceful degradation required
        err_code = f"keep_sync_error: {type(exc).__name__}"
        log.warning("keep sync failed (%s)", type(exc).__name__)
        session.rollback()
        _record_heartbeat(session, ok=False, error=err_code)
        return KeepSyncResult(ok=False, pulled=0, pushed=0, error=err_code)
