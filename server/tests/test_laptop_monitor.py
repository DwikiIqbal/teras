from datetime import datetime, timedelta, timezone

from app.agent.gate import needs_approval
from app.agent.laptop_store import LaptopStore


def test_laptop_store_online_cutoff_and_command_ttl():
    store = LaptopStore(online_ttl_seconds=20, command_ttl_seconds=300)
    t0 = datetime(2026, 12, 25, 12, 0, tzinfo=timezone.utc)

    assert store.snapshot(now=t0)["online"] is False
    queued = store.enqueue_command("send_prompt", conversation_id="c1", prompt="status?", now=t0)
    assert queued["status"] == "queued"

    # After 6 minutes (past 5-min TTL), command expires instead of firing on wakeup
    cmds_late = store.record_heartbeat(
        {"hostname": "LAPTOP-DEMO", "tailscale_dns_name": "laptop.example.ts.net", "vnc_ready": True, "sessions": []},
        now=t0 + timedelta(minutes=6),
    )
    assert cmds_late == []
    snap = store.snapshot(vnc_ws_token="vnc-tok", now=t0 + timedelta(minutes=6, seconds=5))
    assert snap["online"] is True
    assert snap["vnc_ws_url"] == "wss://laptop.example.ts.net:8790/vnc"
    assert snap["vnc_ws_token"] == "vnc-tok"
    assert snap["recent_commands"][0]["status"] == "expired"

    # Past 20s heartbeat cutoff -> offline and VNC token withheld
    snap_off = store.snapshot(vnc_ws_token="vnc-tok", now=t0 + timedelta(minutes=6, seconds=25))
    assert snap_off["online"] is False
    assert snap_off["vnc_ws_token"] is None


def test_laptop_mcp_gate_keeps_read_auto_and_intervene_hard_gated():
    assert needs_approval("hybrid", set(), "teras_get_laptop_sessions", {}) == (False, "read")
    assert needs_approval(
        "hybrid",
        set(),
        "call_mcp_tool",
        {"ServerName": "teras", "ToolName": "teras_get_laptop_sessions", "Arguments": {}},
        tool_kind="execute",
    ) == (False, "read")
    assert needs_approval("auto", {"teras_laptop_intervene"}, "teras_laptop_intervene", {"action": "send_prompt"}) == (
        True,
        "external",
    )
    assert needs_approval(
        "auto",
        {"call_mcp_tool"},
        "call_mcp_tool",
        {"ServerName": "teras", "ToolName": "teras_laptop_intervene", "Arguments": {"action": "send_prompt"}},
        tool_kind="execute",
    ) == (True, "external")
