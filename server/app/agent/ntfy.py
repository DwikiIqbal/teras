import httpx

from app.config import Settings


def _ascii_header(text: str, limit: int = 120) -> str:
    return text.encode("ascii", errors="ignore").decode("ascii").strip()[:limit] or "Teras Agent"


async def send_ntfy(
    settings: Settings,
    title: str,
    message: str,
    session_id: str | None = None,
    priority: str = "default",
) -> None:
    if not settings.ntfy_url:
        return
    url = f"{settings.ntfy_url.rstrip('/')}/{settings.ntfy_topic}"
    headers = {"Title": _ascii_header(title), "Priority": _ascii_header(priority, 32)}
    if session_id:
        headers["Click"] = _ascii_header(f"teras://agent/{session_id}", 200)
    if settings.ntfy_token:
        headers["Authorization"] = f"Bearer {settings.ntfy_token}"
    try:
        async with httpx.AsyncClient(timeout=5.0) as client:
            await client.post(url, content=message.encode("utf-8"), headers=headers)
    except (httpx.HTTPError, UnicodeError):
        # Notification failures must never crash an active agent turn.
        return
