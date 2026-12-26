#!/usr/bin/env bash
set -euo pipefail

echo "=== 1. Isolation & User Check ==="
echo "WHOAMI: $(whoami) (uid=$(id -u))"
test "$(whoami)" = "teras-agent"
test ! -d /home/dwiki/immich-app
test ! -d /home/dwiki/NAS
echo "WORKSPACE_LS: $(ls -A /workspace | wc -l) entries"

echo "=== 2. agy Binary & Auth Check ==="
agy --version
if agy login --status; then
  echo "AUTH_STATUS: SIGNED_IN"
else
  echo "AUTH_STATUS: NOT_SIGNED_IN"
  exit 2
fi

echo "=== 3. Non-interactive stream-json & Web Check ==="
agy -p "Reply with exactly OK_SPIKE and nothing else." --output-format stream-json --mode plan | head -n 40

echo "=== 4. ACP Handshake Check ==="
python3 - <<'PY'
import json, subprocess, sys
proc = subprocess.Popen(
    ["agy", "acp", "--stdio"],
    stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True
)
req = {
    "jsonrpc": "2.0", "id": 1, "method": "initialize",
    "params": {"protocolVersion": 1, "clientCapabilities": {}}
}
proc.stdin.write(json.dumps(req) + "\n")
proc.stdin.flush()
line = proc.stdout.readline()
print("ACP_INIT_REPLY:", line.strip()[:300])
proc.terminate()
PY
