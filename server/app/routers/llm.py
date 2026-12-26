"""Scoped OpenAI-compatible LLM proxy for Hermes -> 9Router with model fallback."""
import logging

import httpx
from fastapi import APIRouter, Depends, Request, Response
from fastapi.responses import JSONResponse, StreamingResponse

from app.auth import get_app_settings, require_hermes_token
from app.config import Settings

log = logging.getLogger("app.llm")

router = APIRouter(prefix="/v1/llm", dependencies=[Depends(require_hermes_token)])


def _model_list(settings: Settings) -> list[str]:
    return [m.strip() for m in settings.llm_models.split(",") if m.strip()]


def _upstream_headers(settings: Settings) -> dict[str, str]:
    headers = {"Content-Type": "application/json"}
    if settings.llm_api_key:
        headers["Authorization"] = f"Bearer {settings.llm_api_key}"
    return headers


@router.get("/models")
def list_models():
    return {"data": [{"id": "teras"}]}


@router.post("/chat/completions")
async def chat_completions(request: Request, settings: Settings = Depends(get_app_settings)):
    body = await request.json()
    if not isinstance(body, dict):
        return JSONResponse({"error": "invalid request body"}, status_code=400)

    models = _model_list(settings)
    if not models:
        return JSONResponse({"error": "llm upstream unavailable"}, status_code=502)

    url = settings.llm_base_url.rstrip("/") + "/chat/completions"
    headers = _upstream_headers(settings)
    injected = getattr(request.app.state, "llm_http", None)
    client = injected or httpx.Client(timeout=settings.hermes_timeout_s)
    owns_client = injected is None
    stream_mode = bool(body.get("stream"))

    try:
        for model in models:
            payload = {**body, "model": model}
            if stream_mode:
                try:
                    req = client.build_request("POST", url, json=payload, headers=headers)
                    resp = client.send(req, stream=True)
                except (httpx.TransportError, httpx.TimeoutException) as exc:
                    log.warning("llm: %s failed (%s), trying next", model, type(exc).__name__)
                    continue

                if resp.status_code == 429 or resp.status_code >= 500:
                    log.warning("llm: %s failed (%s), trying next", model, resp.status_code)
                    resp.close()
                    continue

                if 400 <= resp.status_code < 500:
                    content = resp.read()
                    media = resp.headers.get("content-type", "application/json")
                    resp.close()
                    if owns_client:
                        client.close()
                    return Response(content=content, status_code=resp.status_code, media_type=media)

                def _stream(r=resp, c=client, own=owns_client):
                    try:
                        yield from r.iter_bytes()
                    finally:
                        r.close()
                        if own:
                            c.close()

                owns_client = False  # closed by _stream generator
                return StreamingResponse(_stream(), status_code=resp.status_code, media_type="text/event-stream")

            try:
                resp = client.post(url, json=payload, headers=headers)
            except (httpx.TransportError, httpx.TimeoutException) as exc:
                log.warning("llm: %s failed (%s), trying next", model, type(exc).__name__)
                continue

            if resp.status_code == 429 or resp.status_code >= 500:
                log.warning("llm: %s failed (%s), trying next", model, resp.status_code)
                continue

            return Response(
                content=resp.content,
                status_code=resp.status_code,
                media_type=resp.headers.get("content-type", "application/json"),
            )

        return JSONResponse({"error": "llm upstream unavailable"}, status_code=502)
    finally:
        if owns_client:
            client.close()
