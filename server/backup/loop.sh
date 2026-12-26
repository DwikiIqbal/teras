#!/bin/sh
# Runs backup.sh once a day at 02:30 local time (TZ is set by compose).
last=""
echo "backup loop started, TZ=${TZ:-unset}"
while true; do
  today=$(date +%Y%m%d)
  if [ "$(date +%H%M)" = "0230" ] && [ "$today" != "$last" ]; then
    if sh /backup/backup.sh; then
      last="$today"
    else
      echo "backup failed, will retry" >&2
    fi
  fi
  sleep 30
done
