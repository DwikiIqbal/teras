"""The "Server" page: stats and a fixed list of actions, relayed to the host agent (host_agent/teras_agent.py) over
its unix socket. The API holds no Docker access itself."""
from typing import Any

import httpx
from fastapi import APIRouter, Depends, HTTPException, status

from app.auth import get_app_settings, require_token
from app.config import Settings

router = APIRouter(prefix="/v1/server", dependencies=[Depends(require_token)])

# Mirrors ACTIONS in the agent; checked here too so an unknown name never leaves the API.
ACTIONS = {"close_hermes_browser", "close_libreoffice", "restart_teras_worker", "restart_teras_hermes",
           "restart_teras_api"}


class AgentDown(Exception):
    pass


class AgentClient:
    def __init__(self, socket_path: str, token: str | None):
        self.socket_path, self.token = socket_path, token

    def _call(self, method: str, path: str, timeout: float) -> dict[str, Any]:
        if not self.token:
            raise AgentDown()
        try:
            with httpx.Client(transport=httpx.HTTPTransport(uds=self.socket_path), timeout=timeout) as c:
                r = c.request(method, f"http://agent{path}", headers={"Authorization": f"Bearer {self.token}"})
        except (httpx.HTTPError, OSError) as e:
            raise AgentDown() from e
        if r.status_code != 200:
            raise AgentDown()
        return r.json()

    def stats(self) -> dict[str, Any]:
        return self._call("GET", "/stats", 30)

    def action(self, name: str) -> dict[str, Any]:
        return self._call("POST", f"/actions/{name}", 150)


def get_agent(settings: Settings = Depends(get_app_settings)) -> AgentClient:
    return AgentClient(settings.agent_socket, settings.agent_token)


_DOWN = "Agen server belum jalan (teras-agent). Jalankan deploy ulang."


@router.get("")
def server_stats(agent: AgentClient = Depends(get_agent)) -> dict[str, Any]:
    try:
        return agent.stats()
    except AgentDown:
        raise HTTPException(status.HTTP_503_SERVICE_UNAVAILABLE, _DOWN) from None


@router.post("/actions/{name}")
def server_action(name: str, agent: AgentClient = Depends(get_agent)) -> dict[str, Any]:
    if name not in ACTIONS:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Aksi tidak dikenal")
    try:
        return agent.action(name)
    except AgentDown:
        raise HTTPException(status.HTTP_503_SERVICE_UNAVAILABLE, _DOWN) from None
