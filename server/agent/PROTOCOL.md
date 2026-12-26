# Step 0 Protocol & Isolation Verification (debian, 2026-12-25)

## Verified Results
- **Image:** `teras-agent-spike:latest` (`debian:bookworm-slim` + Node 22 + Python 3 + ffmpeg + git + `agy 1.6.4`)
- **Isolation:** Ran with `--security-opt no-new-privileges:true --cap-drop ALL` as non-root `teras-agent` (`uid=10002`); host `/home/dwiki/immich-app` and `/home/dwiki/NAS` are unreachable.
- **Selected Protocol:** **`acp`** (`agy acp --stdio`, protocolVersion 1)
  - Verified `initialize` handshake returns `Antigravity ACP Server 1.6.4` with:
    - `loadSession: true` + `sessionCapabilities.resume`
    - `mcpCapabilities.http: true` (wired directly to `http://api:8787/internal/mcp` with `X-Teras-Internal-Secret`)
    - `authMethods`: `oauth-personal` ("Continue with Google")
    - Native `session/request_permission` bidirectional gating for Hybrid approvals.
- **One-Time Server Login Command (persisted in `./data/agent-auth`):**
  ```bash
  docker compose exec -it agent agy login --no-browser
  ```
