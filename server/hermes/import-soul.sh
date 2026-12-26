#!/bin/sh
# Run on the server by the owner: sh ~/pusat-pribadi/hermes/import-soul.sh [path-ke-zip]
# Extracts ONLY SOUL.md from the old Hermes backup zip; never extracts .env, auth.json, Telegram files, or state.db.
set -eu
cd "$(dirname "$0")/.."

zip="${1:-$HOME/hermes-backup-2026-12-05-012231.zip}"
if [ ! -f "$zip" ]; then
    echo "File backup Hermes tidak ditemukan: $zip" >&2
    exit 1
fi

soul_entry=$(unzip -Z1 "$zip" | grep -E '(^|/)SOUL\.md$' | head -n 1 || true)
if [ -z "$soul_entry" ]; then
    echo "SOUL.md tidak ditemukan di dalam arsip: $zip" >&2
    exit 1
fi

unzip -p "$zip" "$soul_entry" | docker compose run --rm -T --no-deps --user root --entrypoint sh hermes -c '
    mkdir -p /opt/data
    cat > /opt/data/SOUL.md
    chown 10000:10000 /opt/data /opt/data/SOUL.md
    chmod 644 /opt/data/SOUL.md
'
echo "SOUL.md berhasil disalin ke data/hermes/SOUL.md"
