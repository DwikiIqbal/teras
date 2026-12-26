#!/bin/sh
# One PostgreSQL dump into $BACKUP_DIR (default /backups), keeping the newest 30.
# A failed or empty dump exits non-zero, leaves no file and never triggers rotation.
set -eu
set -o pipefail

dir="${BACKUP_DIR:-/backups}"
name="$dir/pp-$(date +%Y%m%d-%H%M).sql.gz"
tmp="$name.part"
trap 'rm -f "$tmp"' EXIT

pg_dump -h db -U pp pp | gzip > "$tmp"

size=$(wc -c < "$tmp")
if [ "$size" -lt 100 ]; then
  echo "backup FAILED: dump suspiciously small ($size bytes)" >&2
  exit 1
fi

mv "$tmp" "$name"
echo "backup written: $name ($size bytes)"

ls -1t "$dir"/pp-*.sql.gz | tail -n +31 | xargs -r rm -f

