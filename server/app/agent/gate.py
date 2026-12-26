from pathlib import PurePosixPath
import re
from typing import Literal

RiskLevel = Literal["read", "write", "shell", "external", "destructive", "unknown"]

_READ_TOOLS = {
    "read_file",
    "list_dir",
    "find_by_name",
    "grep_search",
    "search_web",
    "list_resources",
    "read_resource",
    "teras_get_recent_notifications",
    "teras_get_wallets_and_categories",
    "teras_get_server_health",
    "teras_get_laptop_sessions",
}

_WRITE_TOOLS = {
    "write_file",
    "edit_file",
    "replace_file_content",
    "multi_replace_file_content",
    "workspace_write_file",
}

_SHELL_TOOLS = {"run_command", "bash", "shell", "exec", "execute", "workspace_run_command"}

_EXTERNAL_PATTERNS = re.compile(
    r"(youtube_publish|publish|telegram_send|whatsapp_send|send_email|send_message_external|webhook_post|teras_laptop_intervene)",
    re.IGNORECASE,
)

_DESTRUCTIVE_CMD = re.compile(
    r"("
    r"\brm\s+(?:.*\s)?(?:-[^\s]*r[^\s]*f|-[^\s]*f[^\s]*r|-[^\s]*r\b.*\s-[^\s]*f\b|-[^\s]*f\b.*\s-[^\s]*r\b|--recursive.*--force|--force.*--recursive)"
    r"|\bfind\b.*\s-delete\b"
    r"|\bmkfs\b"
    r"|\bdd\b.*\bof=/dev/"
    r"|\bshutdown\b|\breboot\b"
    r"|:\(\)\{.*\};:"
    r"|\bchmod\b.*777.*\s/"
    r"|\bdocker\s+system\s+prune\b"
    r"|shutil\.rmtree\b"
    r")",
    re.IGNORECASE,
)


def _extract_command(args: dict) -> str:
    for key in ("CommandLine", "command", "cmd", "script"):
        if args.get(key):
            return str(args[key])
    return ""


_PATH_KEYS = ("Path", "path", "TargetFile", "file", "DirectoryPath", "directory")


def _extract_path(args: dict) -> str | None:
    for key in _PATH_KEYS:
        val = args.get(key)
        if val:
            return str(val)
    return None


def _path_within_workspace(args: dict, workspace_root: str = "/workspace") -> bool:
    raw = _extract_path(args)
    if not raw:
        return False
    p = PurePosixPath(raw.replace("\\", "/"))
    if ".." in p.parts:
        return False
    ws = PurePosixPath(workspace_root.replace("\\", "/"))
    if not p.is_absolute():
        return True
    try:
        p.relative_to(ws)
        return True
    except ValueError:
        return False


def classify_tool(tool_name: str, tool_args: dict | None = None, tool_kind: str | None = None) -> RiskLevel:
    name = (tool_name or "").strip().lower()
    kind = (tool_kind or "").strip().lower()
    args = tool_args or {}

    # Unwrap Antigravity ACP `call_mcp_tool` wrapper so read-only MCP tools auto-run
    # and external MCP tools (e.g. teras_laptop_intervene) stay hard-gated even in Auto mode.
    if name == "call_mcp_tool":
        inner = str(args.get("ToolName") or args.get("tool_name") or args.get("name") or "").strip().lower()
        if inner:
            name = inner
            kind = ""

    if _EXTERNAL_PATTERNS.search(name):
        return "external"

    if kind == "delete" or "delete" in name or "remove" in name:
        return "destructive"

    if kind == "execute" or name in _SHELL_TOOLS or "command" in name or "shell" in name:
        cmd = _extract_command(args) or name
        if _DESTRUCTIVE_CMD.search(cmd):
            return "destructive"
        return "shell"

    if kind in ("edit", "write") or name in _WRITE_TOOLS or "write" in name or "edit" in name:
        return "write"

    if kind == "read" or name in _READ_TOOLS or name.startswith(("get_", "list_", "read_")):
        return "read"

    # Unknown tools fail closed even in Auto mode.
    return "unknown"


def needs_approval(
    mode: str,
    approved_tools: set[str],
    tool_name: str,
    tool_args: dict | None = None,
    tool_kind: str | None = None,
    workspace_root: str = "/workspace",
) -> tuple[bool, RiskLevel]:
    risk = classify_tool(tool_name, tool_args, tool_kind=tool_kind)
    args = tool_args or {}
    if risk == "read":
        if _extract_path(args) and not _path_within_workspace(args, workspace_root=workspace_root):
            return True, risk
        return False, risk
    # Hard-gated: external publish, destructive commands, and unknown tools never auto-bypass.
    if risk in ("external", "destructive", "unknown"):
        return True, risk
    if risk == "write" and not _path_within_workspace(args, workspace_root=workspace_root):
        return True, risk
    if mode == "auto":
        return False, risk
    normalized = {t.strip().lower() for t in approved_tools}
    if (tool_name or "").strip().lower() in normalized:
        return False, risk
    return True, risk
