from collections import deque
from datetime import datetime, timedelta, timezone
import threading
from typing import Any
from uuid import uuid4


def _utcnow() -> datetime:
    return datetime.now(timezone.utc)


class LaptopStore:
    """Thread-safe ephemeral state for the Windows laptop companion daemon.

    Heartbeats expire after 20s (offline); queued intervention commands expire
    after 5 minutes so stale commands never fire when a sleeping laptop wakes.
    """

    def __init__(self, online_ttl_seconds: float = 20.0, command_ttl_seconds: float = 300.0) -> None:
        self._lock = threading.Lock()
        self.online_ttl = timedelta(seconds=online_ttl_seconds)
        self.command_ttl = timedelta(seconds=command_ttl_seconds)
        self._last_seen: datetime | None = None
        self._heartbeat: dict[str, Any] = {}
        self._pending_commands: list[dict[str, Any]] = []
        self._recent_commands: deque[dict[str, Any]] = deque(maxlen=10)

    def _prune_expired_locked(self, now: datetime) -> None:
        keep: list[dict[str, Any]] = []
        for cmd in self._pending_commands:
            if cmd["expires_at"] <= now:
                self._recent_commands.appendleft(
                    {
                        "id": cmd["id"],
                        "action": cmd["action"],
                        "conversation_id": cmd.get("conversation_id"),
                        "status": "expired",
                        "output": "Command expired before laptop picked it up",
                        "finished_at": now.isoformat(),
                    }
                )
            else:
                keep.append(cmd)
        self._pending_commands = keep

    def record_heartbeat(self, payload: dict[str, Any], now: datetime | None = None) -> list[dict[str, Any]]:
        ts = now or _utcnow()
        with self._lock:
            self._prune_expired_locked(ts)
            self._last_seen = ts
            self._heartbeat = dict(payload)
            due = [
                {
                    "id": c["id"],
                    "action": c["action"],
                    "conversation_id": c.get("conversation_id"),
                    "prompt": c.get("prompt"),
                }
                for c in self._pending_commands
            ]
            self._pending_commands = []
            return due

    def enqueue_command(
        self,
        action: str,
        conversation_id: str | None = None,
        prompt: str | None = None,
        now: datetime | None = None,
    ) -> dict[str, Any]:
        ts = now or _utcnow()
        cmd = {
            "id": str(uuid4()),
            "action": action,
            "conversation_id": conversation_id,
            "prompt": prompt,
            "created_at": ts,
            "expires_at": ts + self.command_ttl,
        }
        with self._lock:
            self._prune_expired_locked(ts)
            self._pending_commands.append(cmd)
        return {"command_id": cmd["id"], "status": "queued"}

    def record_command_result(
        self,
        command_id: str,
        status: str,
        output: str = "",
        action: str = "",
        conversation_id: str | None = None,
        now: datetime | None = None,
    ) -> dict[str, Any]:
        ts = now or _utcnow()
        entry = {
            "id": command_id,
            "action": action,
            "conversation_id": conversation_id,
            "status": status,
            "output": output[:4000],
            "finished_at": ts.isoformat(),
        }
        with self._lock:
            self._recent_commands.appendleft(entry)
        return entry

    def snapshot(self, vnc_ws_token: str | None = None, now: datetime | None = None) -> dict[str, Any]:
        ts = now or _utcnow()
        with self._lock:
            self._prune_expired_locked(ts)
            online = self._last_seen is not None and (ts - self._last_seen) <= self.online_ttl
            hb = dict(self._heartbeat)
            dns = str(hb.get("tailscale_dns_name") or "").strip().rstrip(".")
            vnc_port = int(hb.get("vnc_ws_port") or 8790)
            vnc_url = f"wss://{dns}:{vnc_port}/vnc" if (dns and hb.get("vnc_ready")) else None
            return {
                "online": online,
                "last_seen_at": self._last_seen.isoformat() if self._last_seen else None,
                "hostname": hb.get("hostname"),
                "tailscale_dns_name": dns or None,
                "vnc_ready": bool(online and hb.get("vnc_ready") and vnc_url),
                "vnc_ws_url": vnc_url,
                "vnc_ws_token": vnc_ws_token if (online and vnc_url) else None,
                "cpu_percent": hb.get("cpu_percent"),
                "ram_used_gb": hb.get("ram_used_gb"),
                "active_agy_count": int(hb.get("active_agy_count") or 0),
                "sessions": list(hb.get("sessions") or []),
                "recent_commands": list(self._recent_commands),
            }
