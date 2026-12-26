from pathlib import Path
import re

import yaml

ROOT = Path(__file__).resolve().parents[1]
compose = yaml.safe_load((ROOT / "docker-compose.yml").read_text(encoding="utf-8"))

REQUIRED_DISABLED_TOOLSETS = {
    "terminal",
    "file",
    "browser",
    "code_execution",
    "delegation",
    "image_gen",
    "vision",
    "web",
    "search",
    "tts",
    "messaging",
    "discord",
    "discord_admin",
    "debugging",
    "computer_use",
}


def test_project_name():
    assert compose["name"] == "pusat-pribadi"


def test_api_only_on_localhost():
    assert compose["services"]["api"]["ports"] == ["127.0.0.1:8787:8787"]


def test_db_not_published():
    assert "ports" not in compose["services"]["db"]


def test_backup_not_published():
    assert "ports" not in compose["services"]["backup"]


def test_worker_runs_sync_loop_without_ports_or_volumes():
    worker = compose["services"]["worker"]
    assert worker["build"] == "."
    assert worker["env_file"] == ".env"
    assert worker["command"] == "python -m app.cli sync-loop"
    assert "ports" not in worker
    assert "volumes" not in worker
    assert worker["depends_on"]["db"]["condition"] == "service_healthy"


def test_backup_stays_on_server_without_drive_upload():
    backup = compose["services"]["backup"]
    assert backup["entrypoint"] == ["sh", "/backup/loop.sh"]
    assert "RCLONE_REMOTE" not in backup["environment"]
    assert not any("rclone" in v for v in backup["volumes"])
    assert "rclone" not in (ROOT / "backup" / "backup.sh").read_text(encoding="utf-8")


def test_backup_keeps_30_local_dumps():
    script = (ROOT / "backup" / "backup.sh").read_text(encoding="utf-8")
    assert "tail -n +31" in script


def test_deploy_reparses_after_rebuild():
    assert "python -m app.cli reparse" in (ROOT / "scripts" / "deploy.sh").read_text(encoding="utf-8")


def test_volumes_stay_inside_project():
    for svc in compose["services"].values():
        for v in svc.get("volumes", []):
            assert v.startswith("./"), v
    assert "volumes" not in compose  # no named/external volumes


def test_no_privileged_or_host_network():
    for name, svc in compose["services"].items():
        assert not svc.get("privileged", False)
        if name == "llm-bridge":
            assert svc.get("network_mode") == "host"
        else:
            assert svc.get("network_mode") is None


def test_hermes_isolated():
    hermes = compose["services"]["hermes"]
    assert hermes["networks"] == ["hermes_net"]
    assert compose["networks"]["hermes_net"]["internal"] is True
    assert hermes["volumes"] == ["./data/hermes:/opt/data"]
    assert "env_file" not in hermes
    assert "ports" not in hermes
    assert hermes["cap_drop"] == ["ALL"]
    assert "no-new-privileges:true" in hermes["security_opt"]
    assert "@sha256:" in hermes["image"]

    serialized = yaml.safe_dump(hermes)
    lower = serialized.lower()
    for forbidden in ("docker.sock", "/var/run", "immich"):
        assert forbidden not in lower, forbidden
    for upper_forbidden in ("POSTGRES", "GMAIL", "GEMINI"):
        assert upper_forbidden not in serialized, upper_forbidden


def test_no_service_mounts_docker_sock():
    for svc in compose["services"].values():
        for v in svc.get("volumes", []):
            assert "docker.sock" not in v


def test_api_on_both_networks_and_backups_ro():
    api = compose["services"]["api"]
    assert set(api["networks"]) == {"default", "hermes_net"}
    assert "./backups:/backups:ro" in api["volumes"]


def test_llm_bridge_host_network_no_ports():
    bridge = compose["services"]["llm-bridge"]
    assert bridge["network_mode"] == "host"
    assert "ports" not in bridge
    assert bridge["cap_drop"] == ["ALL"]
    assert "no-new-privileges:true" in bridge["security_opt"]
    assert "@sha256:" in bridge["image"]


def test_hermes_config_disables_host_toolsets():
    cfg = yaml.safe_load((ROOT / "hermes" / "config.yaml").read_text(encoding="utf-8"))
    assert cfg["model"]["default"] == "teras"
    assert cfg["model"]["base_url"] == "http://api:8787/v1/llm"
    assert cfg["mcp_servers"]["teras"]["url"].startswith("http://api:8787/mcp")
    assert REQUIRED_DISABLED_TOOLSETS.issubset(set(cfg["agent"]["disabled_toolsets"]))


def test_seed_cron_matches_hermes_cli():
    script = (ROOT / "hermes" / "seed-cron.sh").read_text(encoding="utf-8")
    assert "--timezone Asia/Jakarta" in script
    for name in ("briefing-pagi", "briefing-malam", "cek-limit", "deadline-tugas"):
        assert name in script
    for bad_flag in ("--schedule", "--prompt", "--toolsets"):
        assert bad_flag not in script


def test_deploy_generates_tokens_without_printing():
    script = (ROOT / "scripts" / "deploy.sh").read_text(encoding="utf-8")
    assert "PP_HERMES_TOOL_TOKEN" in script
    assert "PP_HERMES_API_KEY" in script
    token_vars = ("$tool_token", "$api_key", "$PP_HERMES_TOOL_TOKEN", "$PP_HERMES_API_KEY", "$hermes_tool_token", "$hermes_api_key")
    for raw_line in script.splitlines():
        line = raw_line.strip()
        if not line or line.startswith("#"):
            continue
        is_echo = line.startswith("echo ")
        is_unredirected_printf = line.startswith("printf ") and ">>" not in line and ">" not in line
        if is_echo or is_unredirected_printf:
            assert not any(re.search(re.escape(v) + r"\b", line) for v in token_vars), line


def test_files_copied_to_linux_have_lf_endings():
    # The repo is checked out on Windows and scp'd to the server: CRLF would break sh and .env parsing.
    for rel in [
        "backup/backup.sh",
        ".env.example",
        "Dockerfile",
        "docker-compose.yml",
        "scripts/deploy.sh",
        "hermes/config.yaml",
        "hermes/import-soul.sh",
        "hermes/seed-cron.sh",
    ]:
        assert b"\r\n" not in (ROOT / rel).read_bytes(), rel
