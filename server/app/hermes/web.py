"""SSRF-safe read-only web search and webpage text extraction for Hermes (via api)."""
import html
import ipaddress
import re
import socket
from urllib.parse import parse_qs, urljoin, urlparse

import httpx

from app.docs import strip_html

USER_AGENT = "Mozilla/5.0 (X11; Linux x86_64) TerasReader/1.0"
MAX_WEB_BYTES = 2 * 1024 * 1024
DDG_HTML_URL = "https://html.duckduckgo.com/html/"

_TITLE_RE = re.compile(r"<title[^>]*>(.*?)</title>", re.IGNORECASE | re.DOTALL)
_DDG_RESULT_RE = re.compile(
    r'<a[^>]+class="[^"]*result__a[^"]*"[^>]+href="([^"]+)"[^>]*>(.*?)</a>',
    re.IGNORECASE | re.DOTALL,
)
_DDG_SNIPPET_RE = re.compile(
    r'<a[^>]+class="[^"]*result__snippet[^"]*"[^>]*>(.*?)</a>|<div[^>]+class="[^"]*result__snippet[^"]*"[^>]*>(.*?)</div>',
    re.IGNORECASE | re.DOTALL,
)


def is_public_url(url: str) -> bool:
    """Return True only when URL is http(s) and every resolved DNS IP is globally routable."""
    try:
        parsed = urlparse(url.strip())
    except ValueError:
        return False
    if parsed.scheme not in ("http", "https") or not parsed.hostname:
        return False
    port = parsed.port or (443 if parsed.scheme == "https" else 80)
    try:
        infos = socket.getaddrinfo(parsed.hostname, port, type=socket.SOCK_STREAM)
    except OSError:
        return False
    if not infos:
        return False
    for info in infos:
        raw_ip = info[4][0].split("%", 1)[0]
        try:
            ip = ipaddress.ip_address(raw_ip)
        except ValueError:
            return False
        if not ip.is_global:
            return False
    return True


def _unwrap_ddg_url(href: str) -> str:
    clean = html.unescape(href.strip())
    if clean.startswith("//"):
        clean = "https:" + clean
    parsed = urlparse(clean)
    if "duckduckgo.com" in (parsed.netloc or "") and parsed.path.startswith("/l/"):
        uddg = parse_qs(parsed.query).get("uddg")
        if uddg and uddg[0]:
            return uddg[0]
    return clean


def search_web(query: str, max_results: int = 5, http: httpx.Client | None = None) -> dict:
    """Search the web via DuckDuckGo HTML without giving Hermes direct internet access."""
    clean_query = query.strip()
    if not clean_query:
        return {"error": "Kata kunci pencarian kosong", "results": []}
    limit = max(1, min(int(max_results), 10))
    client = http or httpx.Client(timeout=15.0, follow_redirects=False)
    owns = http is None
    try:
        resp = client.post(
            DDG_HTML_URL,
            data={"q": clean_query},
            headers={"User-Agent": USER_AGENT},
            timeout=15.0,
        )
    except (httpx.TransportError, httpx.TimeoutException) as exc:
        return {"error": f"Pencarian gagal ({type(exc).__name__})", "results": []}
    finally:
        if owns:
            client.close()

    if resp.status_code != 200:
        return {"error": f"Pencarian gagal (HTTP {resp.status_code})", "results": []}

    body = resp.text
    links = _DDG_RESULT_RE.findall(body)
    snippets = [strip_html(a or b) for a, b in _DDG_SNIPPET_RE.findall(body)]
    results: list[dict] = []
    for idx, (href, raw_title) in enumerate(links):
        target = _unwrap_ddg_url(href)
        title = strip_html(raw_title)
        if not title or not target.startswith(("http://", "https://")):
            continue
        results.append({
            "title": title,
            "url": target,
            "snippet": snippets[idx] if idx < len(snippets) else "",
        })
        if len(results) >= limit:
            break
    return {"query": clean_query, "results": results}


def read_webpage(url: str, max_chars: int = 8000, http: httpx.Client | None = None) -> dict:
    """Fetch a public HTTP(S) page safely (SSRF-checked on every hop) and return plain text."""
    target = url.strip()
    if not is_public_url(target):
        return {"error": "URL ditolak (hanya http/https publik yang diizinkan)"}

    limit = max(500, min(int(max_chars), 16_000))
    client = http or httpx.Client(timeout=15.0, follow_redirects=False)
    owns = http is None
    try:
        resp: httpx.Response | None = None
        for _ in range(4):
            resp = client.get(target, headers={"User-Agent": USER_AGENT}, timeout=15.0)
            if 300 <= resp.status_code < 400 and (loc := resp.headers.get("location")):
                nxt = urljoin(target, loc)
                if not is_public_url(nxt):
                    return {"error": "Redirect ke URL non-publik ditolak"}
                target = nxt
                continue
            break
    except (httpx.TransportError, httpx.TimeoutException) as exc:
        return {"error": f"Gagal membuka halaman ({type(exc).__name__})"}
    finally:
        if owns:
            client.close()

    if resp is None or resp.status_code != 200:
        code = resp.status_code if resp is not None else 0
        return {"error": f"Gagal membuka halaman (HTTP {code})"}

    raw = resp.content[:MAX_WEB_BYTES]
    ctype = (resp.headers.get("content-type") or "").lower()
    decoded = raw.decode("utf-8", errors="replace")
    if "html" in ctype or "<html" in decoded[:512].lower():
        title_m = _TITLE_RE.search(decoded)
        title = strip_html(title_m.group(1)) if title_m else ""
        text = strip_html(decoded)
    else:
        title = ""
        text = decoded.strip()

    truncated = len(text) > limit
    return {
        "url": target,
        "title": title,
        "content": text[:limit],
        "truncated": truncated,
    }
