#!/bin/sh
# Run on the server by the owner after Hermes is healthy: sh ~/pusat-pribadi/hermes/seed-cron.sh
set -eu
cd "$(dirname "$0")/.."

docker compose exec -T hermes hermes cron create \
    --name briefing-pagi \
    --deliver local \
    --timezone Asia/Jakarta \
    "0 7 * * *" \
    "Buat ringkasan pagi Teras untuk Dwiki: cek deadline tugas hari ini/besok lewat list_tasks dan ringkasan pengeluaran lewat get_summary. Kirim notifikasi ke HP dengan send_to_phone hanya jika ada info penting atau pengingat yang layak dikabari."

docker compose exec -T hermes hermes cron create \
    --name briefing-malam \
    --deliver local \
    --timezone Asia/Jakarta \
    "0 21 * * *" \
    "Buat evaluasi malam singkat untuk Dwiki: cek transaksi hari ini lewat list_transactions dan status target lewat list_goals. Kirim ringkasan ke HP dengan send_to_phone hanya jika ada catatan penting atau pengeluaran menonjol hari ini."

docker compose exec -T hermes hermes cron create \
    --name cek-limit \
    --deliver local \
    --timezone Asia/Jakarta \
    "0 */3 * * *" \
    "Periksa semua batas pengeluaran dan target lewat list_goals. Kirim peringatan lewat send_to_phone HANYA jika ada target batas pengeluaran yang sudah mencapai minimal 80% (atau terlampaui). Jika aman semua, jangan panggil send_to_phone."

docker compose exec -T hermes hermes cron create \
    --name deadline-tugas \
    --deliver local \
    --timezone Asia/Jakarta \
    "0 8,18 * * *" \
    "Cek daftar tugas terbuka lewat list_tasks. Kirim pengingat ke HP lewat send_to_phone HANYA jika ada tugas yang jatuh tempo dalam 48 jam ke depan atau sudah lewat tenggat. Jika tidak ada, jangan panggil send_to_phone."
