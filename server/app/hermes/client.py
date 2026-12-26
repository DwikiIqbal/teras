"""HTTP client for calling the isolated Hermes API server."""
import httpx


class HermesUnavailable(Exception):
    """Raised when the Hermes API server cannot be reached or fails."""


class HermesClient:
    def __init__(
        self,
        base_url: str,
        api_key: str | None,
        model: str,
        timeout: float,
        http: httpx.Client | None = None,
    ) -> None:
        self.base_url = base_url.rstrip("/")
        self.api_key = api_key
        self.model = model
        self.timeout = timeout
        self.http = http

    def _headers(self, session_key: str = "teras") -> dict[str, str]:
        headers = {
            "Content-Type": "application/json",
            "X-Hermes-Session-Id": session_key,
        }
        if self.api_key:
            headers["Authorization"] = f"Bearer {self.api_key}"
        return headers

    def reply(self, text: str, session_key: str = "teras") -> str:
        url = f"{self.base_url}/v1/chat/completions"
        payload = {
            "model": self.model,
            "messages": [{"role": "user", "content": text}],
        }
        client = self.http or httpx.Client(timeout=self.timeout)
        owns = self.http is None
        try:
            resp = client.post(url, json=payload, headers=self._headers(session_key), timeout=self.timeout)
        except (httpx.TransportError, httpx.TimeoutException) as exc:
            raise HermesUnavailable(type(exc).__name__) from exc
        finally:
            if owns:
                client.close()

        if resp.status_code < 200 or resp.status_code >= 300:
            raise HermesUnavailable(f"HTTP {resp.status_code}")

        try:
            data = resp.json()
            content = data["choices"][0]["message"]["content"]
        except (ValueError, KeyError, IndexError, TypeError) as exc:
            raise HermesUnavailable("invalid response") from exc

        if not isinstance(content, str) or not content.strip():
            raise HermesUnavailable("empty response")
        return content.strip()

    def is_reachable(self) -> bool:
        url = f"{self.base_url}/health"
        client = self.http or httpx.Client(timeout=2.0)
        owns = self.http is None
        try:
            resp = client.get(url, headers=self._headers(), timeout=2.0)
            return 200 <= resp.status_code < 300
        except (httpx.TransportError, httpx.TimeoutException):
            return False
        finally:
            if owns:
                client.close()
