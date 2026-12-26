#!/bin/sh
# Run on the server: ssh user@your-server "sh ~/teras/scripts/deploy.sh"
# Touches only the Teras compose project.
set -eu
cd "$(dirname "$0")/.."

ensure_secret() {
    var_name="$1"
    if ! grep -q "^${var_name}=." .env; then
        val=$(openssl rand -base64 32 | tr '+/' '-_')
        sed -i "/^${var_name}=/d" .env
        printf '%s=%s\n' "$var_name" "$val" >> .env
        echo "${var_name} dibuat."
    fi
}

# PP_SECRET_KEY encrypts Moodle tokens / iCal links; PP_HERMES_* isolate Hermes auth.
ensure_secret PP_SECRET_KEY
ensure_secret PP_HERMES_TOOL_TOKEN
ensure_secret PP_HERMES_API_KEY
ensure_secret PP_AGENT_TOKEN

echo "== agen host (halaman Server)"
mkdir -p run
(umask 077; sed -n 's/^PP_AGENT_TOKEN=/PP_AGENT_TOKEN=/p' .env | tail -n 1 > .agent.env)
mkdir -p "$HOME/.config/systemd/user"
cp host_agent/teras-agent.service "$HOME/.config/systemd/user/teras-agent.service"
systemctl --user daemon-reload
systemctl --user enable teras-agent.service >/dev/null 2>&1 || true
systemctl --user restart teras-agent.service
sleep 1
systemctl --user is-active teras-agent.service

echo "== folder hermes (milik user container uid 10000)"
docker compose run --rm -T --no-deps --user root --entrypoint sh hermes -c '
    mkdir -p /opt/data
    if [ ! -f /opt/data/config.yaml ]; then
        cat > /opt/data/config.yaml
        echo "data/hermes/config.yaml disalin."
    else
        cat > /dev/null
    fi
    chown 10000:10000 /opt/data /opt/data/config.yaml
' < hermes/config.yaml

hermes_api_key=$(sed -n 's/^PP_HERMES_API_KEY=//p' .env | tail -n 1)
hermes_tool_token=$(sed -n 's/^PP_HERMES_TOOL_TOKEN=//p' .env | tail -n 1)
tmp_env=$(mktemp .hermes-env.XXXXXX)
trap 'rm -f "$tmp_env"' EXIT
(
    umask 077
    printf 'API_SERVER_KEY=%s\nPP_HERMES_TOOL_TOKEN=%s\n' "$hermes_api_key" "$hermes_tool_token" > "$tmp_env"
)
docker compose run --rm -T --no-deps --user root --entrypoint sh hermes -c '
    umask 077
    cat > /opt/data/.env
    chown 10000:10000 /opt/data/.env
    chmod 600 /opt/data/.env
' < "$tmp_env"
rm -f "$tmp_env"

echo "== backup database dulu"
docker compose exec -T backup sh /backup/backup.sh
echo "== folder scan (milik user container uid 10001)"
docker compose run --rm --no-deps --user root --entrypoint sh api -c "mkdir -p /data/scans && chown 10001:10001 /data/scans"
echo "== build & start (api, worker, db, backup, hermes, llm-bridge)"
docker compose up -d --build
sleep 15
echo "== migrasi"
docker compose exec -T api alembic current
echo "== proses ulang notifikasi yang belum terbaca"
docker compose exec -T api python -m app.cli reparse
echo "== status"
docker compose ps --format '{{.Name}}  {{.Status}}'
