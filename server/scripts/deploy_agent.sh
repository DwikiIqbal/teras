#!/usr/bin/env bash
set -euo pipefail
cd ~/pusat-pribadi

sed -i 's/\r$//' agent/runner.py agent/spike_check.sh

docker run --rm -v ~/pusat-pribadi:/mnt alpine:latest sh -c \
  "mkdir -p /mnt/data/agent-auth /mnt/workspace /mnt/data/ntfy /mnt/data/ntfy-auth && chown -R 10002:10002 /mnt/data/agent-auth /mnt/workspace"

if ! grep -q '^PP_AGENT_INTERNAL_SECRET=' .env; then
  SEC=$(python3 -c 'import secrets; print(secrets.token_hex(32))')
  {
    echo ""
    echo "# Antigravity 24/7 Agent"
    echo "PP_AGENT_RUNNER_URL=http://agent:8788"
    echo "PP_AGENT_INTERNAL_SECRET=${SEC}"
    echo "PP_NTFY_URL=http://ntfy"
    echo "PP_NTFY_TOPIC=teras-agent"
    echo "PP_WORKSPACE_ROOT=/workspace"
    echo "AGY_PROTOCOL=acp"
  } >> .env
fi

if ! grep -q '^PP_LAPTOP_AGENT_SECRET=' .env; then
  LSEC=$(python3 -c 'import secrets; print(secrets.token_hex(32))')
  VTOK=$(python3 -c 'import secrets; print(secrets.token_hex(24))')
  {
    echo "PP_LAPTOP_AGENT_SECRET=${LSEC}"
    echo "PP_LAPTOP_VNC_TOKEN=${VTOK}"
  } >> .env
fi

docker compose up -d --build --remove-orphans
docker compose ps
