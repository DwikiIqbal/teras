"""Teras host agent: server stats and a fixed list of safe actions for the Teras "Server" page.

Runs on the host as the owner (systemd --user), stdlib only. Listens on a unix socket that is mounted into the Teras
API container only, and every request needs the shared token (PP_AGENT_TOKEN). It never takes a command, a process id
or a container name from the request: an action is one of ACTIONS, nothing else.
"""
from __future__ import annotations

import http.server
import json
import os
import shutil
import signal
import socketserver
import subprocess
import sys
import time
from datetime import datetime, timezone
from pathlib import Path

COMPOSE_DIR = Path(os.environ.get("TERAS_DIR", Path.home() / "pusat-pribadi"))
HERMES_BROWSER = str(Path.home() / ".hermes" / "browser-profile")

# ---- pure helpers (unit tested) -----------------------------------------------------------------------------------


def parse_meminfo(text: str) -> dict[str, int]:
    kb = {}
    for line in text.splitlines():
        key, _, rest = line.partition(":")
        if rest.strip():
            kb[key] = int(rest.split()[0])
    mb = lambda k: kb.get(k, 0) // 1024  # noqa: E731
    return {"total_mb": mb("MemTotal"), "available_mb": mb("MemAvailable"),
            "used_mb": mb("MemTotal") - mb("MemAvailable"),
            "swap_total_mb": mb("SwapTotal"), "swap_used_mb": mb("SwapTotal") - mb("SwapFree")}


def cpu_percent(stat_a: str, stat_b: str) -> float:
    def split(s: str) -> tuple[int, int]:
        v = [int(x) for x in s.splitlines()[0].split()[1:]]
        idle = v[3] + (v[4] if len(v) > 4 else 0)
        return sum(v), idle
    total_a, idle_a = split(stat_a)
    total_b, idle_b = split(stat_b)
    dt = total_b - total_a
    return round(100.0 * (dt - (idle_b - idle_a)) / dt, 1) if dt > 0 else 0.0


_DESKTOP = ("Xorg", "xfwm4", "xfdesktop", "xfsettingsd", "xfce4-", "xfconfd", "lightdm", "Thunar", "tumblerd",
            "pulseaudio", "at-spi", "gvfs", "xfce4-panel", "panel-", "polkit-gnome", "nm-applet", "light-locker")


def host_group(comm: str, args: str) -> str:
    """Which name the owner knows a host (non-container) process by."""
    if HERMES_BROWSER in args or ".hermes/browser-profile" in args:
        return "Browser Hermes"
    if comm == "hermes" or "/.hermes/" in args or args.startswith("/opt/hermes"):
        return "Hermes Agent"
    if comm.startswith("soffice"):
        return "LibreOffice"
    if comm.startswith("chrome"):
        return "Chrome"
    if comm.startswith("ollama"):
        return "Ollama"
    if "9router" in args or comm.startswith("next-server"):
        return "9router"
    if comm in ("smbd", "nmbd") or comm.startswith("winbind"):
        return "Samba"
    if comm in ("dockerd", "containerd", "docker-proxy") or comm.startswith("containerd-shim"):
        return "Docker"
    if comm == "tailscaled":
        return "Tailscale"
    if comm.startswith(_DESKTOP):
        return "Desktop"
    return "Lainnya"


def container_group(name: str) -> tuple[str, str]:
    """("Teras", "api") for pusat-pribadi-api-1, ("Immich", "server") for immich_server."""
    if name.startswith("pusat-pribadi-"):
        return "Teras", name.removeprefix("pusat-pribadi-").rsplit("-", 1)[0]
    if name.startswith("immich"):
        return "Immich", name.removeprefix("immich_").removeprefix("immich-") or "immich"
    return name, name


def is_in_container(cgroup: str) -> bool:
    """A container's process (system.slice/docker-<id>.scope); dockerd's own docker.service is not."""
    return "/docker-" in cgroup or "/docker/" in cgroup


def mem_usage_mb(s: str) -> int:
    """'121.5MiB / 7.672GiB' -> 121."""
    used = s.split("/")[0].strip()
    for unit, f in (("GiB", 1024), ("MiB", 1), ("KiB", 1 / 1024), ("GB", 1000), ("MB", 1), ("kB", 1 / 1000),
                    ("B", 1 / 1048576)):
        if used.endswith(unit):
            return int(float(used[: -len(unit)]) * f)
    return 0


def build_groups(procs: list[tuple[str, str, int]], containers: list[tuple[str, int]]) -> list[dict]:
    """procs: (comm, args, rss_kb) of host processes; containers: (name, mb). Biggest first."""
    groups: dict[str, dict] = {}
    for comm, args, rss_kb in procs:
        g = groups.setdefault(host_group(comm, args), {"mb": 0, "items": {}})
        g["mb"] += rss_kb / 1024
        g["items"][comm] = g["items"].get(comm, 0) + rss_kb / 1024
    for name, mb in containers:
        group, item = container_group(name)
        g = groups.setdefault(group, {"mb": 0, "items": {}})
        g["mb"] += mb
        g["items"][item] = g["items"].get(item, 0) + mb
    out = []
    for name, g in groups.items():
        items = sorted(g["items"].items(), key=lambda kv: -kv[1])[:6]
        out.append({"name": name, "mb": round(g["mb"]), "container": name in ("Teras", "Immich"),
                    "items": [{"name": k, "mb": round(v)} for k, v in items]})
    return sorted(out, key=lambda g: -g["mb"])


# ---- reading the machine -------------------------------------------------------------------------------------------


def _read(path: str) -> str:
    try:
        return Path(path).read_text()
    except OSError:
        return ""


def host_processes() -> list[tuple[int, str, str, int]]:
    """(pid, comm, args, rss_kb) of processes outside containers."""
    out = []
    for d in Path("/proc").iterdir():
        if not d.name.isdigit():
            continue
        cgroup = _read(f"{d}/cgroup")
        if is_in_container(cgroup):
            continue  # counted by `docker stats` instead
        status = _read(f"{d}/status")
        rss = next((int(line.split()[1]) for line in status.splitlines() if line.startswith("VmRSS:")), 0)
        if rss == 0:
            continue
        comm = _read(f"{d}/comm").strip()
        args = _read(f"{d}/cmdline").replace("\0", " ").strip()
        out.append((int(d.name), comm, args, rss))
    return out


def _docker(*args: str, timeout: float = 20) -> str:
    try:
        return subprocess.run(["docker", *args], capture_output=True, text=True, timeout=timeout).stdout
    except (OSError, subprocess.TimeoutExpired):
        return ""


def containers() -> tuple[list[tuple[str, int]], list[dict]]:
    stats = []
    for line in _docker("stats", "--no-stream", "--format", "{{json .}}").splitlines():
        try:
            row = json.loads(line)
        except ValueError:
            continue
        stats.append((row.get("Name", "?"), mem_usage_mb(row.get("MemUsage", ""))))
    teras = []
    for line in _docker("ps", "-a", "--filter", "label=com.docker.compose.project=pusat-pribadi",
                        "--format", "{{json .}}").splitlines():
        try:
            row = json.loads(line)
        except ValueError:
            continue
        teras.append({"service": container_group(row.get("Names", ""))[1], "state": row.get("State", "?"),
                      "status": row.get("Status", "")})
    return stats, sorted(teras, key=lambda r: r["service"])


def temperature_c() -> float | None:
    for zone in sorted(Path("/sys/class/thermal").glob("thermal_zone*")):
        if _read(f"{zone}/type").strip() == "x86_pkg_temp":
            raw = _read(f"{zone}/temp").strip()
            return round(int(raw) / 1000, 1) if raw.isdigit() else None
    return None


def snapshot() -> dict:
    stat_a = _read("/proc/stat")
    time.sleep(0.5)
    stat_b = _read("/proc/stat")
    procs = host_processes()
    stats, teras = containers()
    disk = shutil.disk_usage("/")
    load = [float(x) for x in _read("/proc/loadavg").split()[:3]] or [0.0, 0.0, 0.0]
    return {
        "at": datetime.now(timezone.utc).isoformat(),
        "uptime_s": int(float(_read("/proc/uptime").split()[0] or 0)),
        "cpu_percent": cpu_percent(stat_a, stat_b) if stat_a and stat_b else 0.0,
        "cores": os.cpu_count() or 1,
        "load": load,
        "temp_c": temperature_c(),
        "mem": parse_meminfo(_read("/proc/meminfo")),
        "disk": {"total_gb": round(disk.total / 1e9), "used_gb": round(disk.used / 1e9)},
        "groups": build_groups([(c, a, r) for _, c, a, r in procs], stats),
        "teras": teras,
        "actions": [{"id": k, "label": v[0], "available": v[1](procs)} for k, v in ACTIONS.items()],
    }


# ---- actions: a fixed list, nothing taken from the request ----------------------------------------------------------


def _pids(procs, match) -> list[int]:
    me = os.getpid()
    return [pid for pid, comm, args, _ in procs if pid != me and match(comm, args)]


def _is_hermes_browser(comm: str, args: str) -> bool:
    return comm.startswith("chrome") and f"--user-data-dir={HERMES_BROWSER}" in args


def _is_libreoffice(comm: str, args: str) -> bool:
    return comm.startswith("soffice")


def _terminate(match) -> str:
    pids = _pids(host_processes(), match)
    for pid in pids:
        try:
            os.kill(pid, signal.SIGTERM)
        except OSError:
            pass
    return f"{len(pids)} proses ditutup" if pids else "Tidak ada yang berjalan"


def _restart(service: str, later: bool = False) -> str:
    cmd = ["docker", "compose", "-p", "pusat-pribadi", "restart", service]
    if later:  # the API answers first; it is the one being restarted
        subprocess.Popen(["sh", "-c", "sleep 2; exec " + " ".join(cmd)], cwd=COMPOSE_DIR,
                         stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, start_new_session=True)
        return "API Teras dimulai ulang sebentar lagi"
    r = subprocess.run(cmd, cwd=COMPOSE_DIR, capture_output=True, text=True, timeout=120)
    return f"{service} dimulai ulang" if r.returncode == 0 else f"Gagal: {r.stderr.strip()[-200:]}"


_ALWAYS = lambda procs: True  # noqa: E731
ACTIONS = {
    "close_hermes_browser": ("Tutup browser Hermes", lambda procs: bool(_pids(procs, _is_hermes_browser)),
                             lambda: _terminate(_is_hermes_browser)),
    "close_libreoffice": ("Tutup LibreOffice", lambda procs: bool(_pids(procs, _is_libreoffice)),
                          lambda: _terminate(_is_libreoffice)),
    "restart_teras_worker": ("Mulai ulang worker Teras", _ALWAYS, lambda: _restart("worker")),
    "restart_teras_hermes": ("Mulai ulang Hermes Teras", _ALWAYS, lambda: _restart("hermes")),
    "restart_teras_api": ("Mulai ulang API Teras", _ALWAYS, lambda: _restart("api", later=True)),
}


def run_action(name: str) -> tuple[int, dict]:
    action = ACTIONS.get(name)
    if action is None:
        return 404, {"detail": "Aksi tidak dikenal"}
    message = action[2]()
    print(f"{datetime.now().isoformat(timespec='seconds')} action {name}: {message}", flush=True)
    return 200, {"id": name, "message": message}


# ---- HTTP over the unix socket --------------------------------------------------------------------------------------


class Handler(http.server.BaseHTTPRequestHandler):
    token = ""

    def _auth(self) -> bool:
        import hmac
        got = self.headers.get("Authorization", "")
        return bool(self.token) and hmac.compare_digest(got, f"Bearer {self.token}")

    def _send(self, code: int, body: dict) -> None:
        data = json.dumps(body).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):  # noqa: N802
        if not self._auth():
            return self._send(401, {"detail": "unauthorized"})
        if self.path == "/stats":
            return self._send(200, snapshot())
        self._send(404, {"detail": "not found"})

    def do_POST(self):  # noqa: N802
        if not self._auth():
            return self._send(401, {"detail": "unauthorized"})
        if self.path.startswith("/actions/"):
            return self._send(*run_action(self.path.removeprefix("/actions/")))
        self._send(404, {"detail": "not found"})

    def log_message(self, *args):  # requests are not logged (actions are, in run_action)
        pass

    def address_string(self):
        return "unix"


def main() -> None:
    class Server(socketserver.ThreadingMixIn, socketserver.UnixStreamServer):  # Linux only
        daemon_threads = True

    sock = Path(sys.argv[1] if len(sys.argv) > 1 else COMPOSE_DIR / "run" / "agent.sock")
    Handler.token = os.environ.get("PP_AGENT_TOKEN", "")
    if not Handler.token:
        sys.exit("PP_AGENT_TOKEN kosong")
    sock.parent.mkdir(parents=True, exist_ok=True)
    sock.parent.chmod(0o711)
    sock.unlink(missing_ok=True)
    with Server(str(sock), Handler) as srv:
        sock.chmod(0o666)  # the API container's user (uid 10001) connects; the token is the gate
        print(f"teras-agent listening on {sock}", flush=True)
        srv.serve_forever()


if __name__ == "__main__":
    main()
