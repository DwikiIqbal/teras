import io
import json
import os
import sys
from pathlib import Path
from unittest import mock

# Import runner module directly from server/agent/runner.py
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "agent"))
import runner  # noqa: E402


def test_select_permission_option_never_allows_on_deny_or_picks_allow_always():
    opts = [
        {"optionId": "opt-always", "kind": "allow_always"},
        {"optionId": "opt-once", "kind": "allow_once"},
        {"optionId": "opt-reject", "kind": "reject_once"},
    ]
    assert runner.select_permission_outcome(opts, allow=True) == {"outcome": "selected", "optionId": "opt-once"}
    assert runner.select_permission_outcome(opts, allow=False) == {"outcome": "selected", "optionId": "opt-reject"}

    # Missing reject_once must return cancelled, NEVER fall back to an allow option
    only_allow = [{"optionId": "opt-always", "kind": "allow_always"}]
    assert runner.select_permission_outcome(only_allow, allow=False) == {"outcome": "cancelled"}
    # Missing allow_once must NEVER silently upgrade to allow_always
    assert runner.select_permission_outcome(only_allow, allow=True) == {"outcome": "cancelled"}


def test_child_env_strips_internal_secret(monkeypatch):
    monkeypatch.setenv("TERAS_AGENT_INTERNAL_SECRET", "super-secret-xyz")
    monkeypatch.setenv("PATH", "/usr/bin")
    env = runner.child_env()
    assert "TERAS_AGENT_INTERNAL_SECRET" not in env
    assert env["PATH"] == "/usr/bin"


def test_acp_permission_with_id_3_does_not_abort_turn():
    # Verify helper distinguishes JSON-RPC response (no method) vs server request (has method)
    perm_req = {"jsonrpc": "2.0", "id": 3, "method": "session/request_permission", "params": {}}
    final_resp = {"jsonrpc": "2.0", "id": 3, "result": {"stopReason": "end_turn"}}
    assert runner.is_prompt_final_response(perm_req, prompt_id=3) is False
    assert runner.is_prompt_final_response(final_resp, prompt_id=3) is True


def test_parse_models_and_legacy_alias_mapping():
    raw = (
        "Fetching available models...\n"
        "gemini-4-neon-high\tGemini Neon (High)\n"
        "gemini-4-carbon-medium\tGemini Carbon (Medium)\n"
        "gemini-4-hydrogen-high\tGemini Hydrogen (High)\n"
    )
    models = runner.parse_models_output(raw)
    assert [m["id"] for m in models] == [
        "gemini-4-neon-high",
        "gemini-4-carbon-medium",
        "gemini-4-hydrogen-high",
    ]
    assert models[0]["family"] == "Neon"
    assert models[1]["family"] == "Carbon"
    assert models[2]["family"] == "Hydrogen"
    assert runner.resolve_model_id("flash") == "gemini-helium-high"
    assert runner.resolve_model_id("pro") == "gemini-4-neon-high"
    assert runner.resolve_model_id("gemini-4-hydrogen-xhigh") == "gemini-4-hydrogen-xhigh"
