"""Server page: the host agent's pure helpers, and the API that relays to it."""
import pytest

from app.routers import server_status
from host_agent import teras_agent as agent

MEMINFO = """MemTotal:        8044972 kB
MemFree:          494592 kB
MemAvailable:    2831156 kB
SwapTotal:       8257532 kB
SwapFree:        6580000 kB
"""


def test_meminfo_in_megabytes():
    m = agent.parse_meminfo(MEMINFO)
    assert m == {"total_mb": 7856, "available_mb": 2764, "used_mb": 5092, "swap_total_mb": 8063, "swap_used_mb": 1638}


def test_cpu_percent_between_two_samples():
    a = "cpu  100 0 100 800 0 0 0 0 0 0\n"
    b = "cpu  150 0 150 900 0 0 0 0 0 0\n"
    assert agent.cpu_percent(a, b) == 50.0


def test_hosts_processes_get_names_the_owner_knows():
    assert agent.host_group("chrome", "/opt/google/chrome/chrome --user-data-dir=/home/dwiki/.hermes/browser-profile/chrome") == "Browser Hermes"
    assert agent.host_group("chrome", "/opt/google/chrome/chrome") == "Chrome"
    assert agent.host_group("hermes", "/opt/hermes/.venv/bin/python -P") == "Hermes Agent"
    assert agent.host_group("soffice.bin", "/usr/lib/libreoffice/program/soffice.bin") == "LibreOffice"
    assert agent.host_group("next-server (v1", "next-server (v16.4.6)") == "9router"
    assert agent.host_group("xfwm4", "xfwm4") == "Desktop"
    assert agent.host_group("smbd", "/usr/sbin/smbd") == "Samba"
    assert agent.host_group("vim", "vim") == "Lainnya"


def test_containers_group_by_project_and_dockerd_is_not_a_container():
    assert agent.container_group("pusat-pribadi-api-1") == ("Teras", "api")
    assert agent.container_group("pusat-pribadi-llm-bridge-1") == ("Teras", "llm-bridge")
    assert agent.container_group("immich_machine_learning") == ("Immich", "machine_learning")
    assert agent.is_in_container("0::/system.slice/docker-2602e4c1035d.scope")
    assert not agent.is_in_container("0::/system.slice/docker.service")
    assert agent.mem_usage_mb("1.156GiB / 7.672GiB") == 1183
    assert agent.mem_usage_mb("121.5MiB / 7.672GiB") == 121


def test_groups_biggest_first_with_members():
    groups = agent.build_groups(
        [("chrome", "x --user-data-dir=/home/dwiki/.hermes/browser-profile/chrome", 1_000_000),
         ("xfwm4", "xfwm4", 300_000)],
        [("immich_server", 1200), ("immich_postgres", 200), ("pusat-pribadi-api-1", 120)])
    assert [(g["name"], g["mb"]) for g in groups] == [
        ("Immich", 1400), ("Browser Hermes", 977), ("Desktop", 293), ("Teras", 120)]
    assert groups[0]["items"][0] == {"name": "server", "mb": 1200} and groups[0]["container"]


def test_unknown_action_is_refused_and_runs_nothing():
    code, body = agent.run_action("rm -rf")
    assert code == 404 and body == {"detail": "Aksi tidak dikenal"}


# ---- API relay --------------------------------------------------------------------------------------------------


class FakeAgent:
    def __init__(self, fail=False):
        self.fail, self.actions = fail, []

    def stats(self):
        if self.fail:
            raise server_status.AgentDown()
        return {"mem": {"total_mb": 7856}, "groups": [], "actions": []}

    def action(self, name):
        if self.fail:
            raise server_status.AgentDown()
        self.actions.append(name)
        return {"id": name, "message": "ok"}


@pytest.fixture
def fake(client):
    f = FakeAgent()
    client.app.dependency_overrides[server_status.get_agent] = lambda: f
    return f


def test_stats_are_relayed(client, auth, fake):
    r = client.get("/v1/server", headers=auth)
    assert r.status_code == 200 and r.json()["mem"]["total_mb"] == 7856


def test_needs_the_api_token(client, fake):
    assert client.get("/v1/server").status_code == 401
    assert client.post("/v1/server/actions/close_hermes_browser").status_code == 401
    assert fake.actions == []


def test_only_known_actions_reach_the_agent(client, auth, fake):
    assert client.post("/v1/server/actions/close_hermes_browser", headers=auth).json()["message"] == "ok"
    assert client.post("/v1/server/actions/shutdown_everything", headers=auth).status_code == 404
    assert fake.actions == ["close_hermes_browser"]


def test_agent_down_is_a_clear_503(client, auth):
    client.app.dependency_overrides[server_status.get_agent] = lambda: FakeAgent(fail=True)
    r = client.get("/v1/server", headers=auth)
    assert r.status_code == 503 and "agen" in r.json()["detail"].lower()
