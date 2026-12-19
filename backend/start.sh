#!/bin/sh
# Brand SMS Support — backend start (PHP built-in server, same style as the main panel).
ROOT="$(cd "$(dirname "$0")" && pwd)"; cd "$ROOT"
PORT="${PORT:-8080}"
mkdir -p data/uploads data/cache
[ -f .env ] || cp .env.example .env
# first start: create the admin account from ADMIN_LOGIN / ADMIN_PASSWORD (in .env or environment)
php scripts/bootstrap-admin.php
export PHP_CLI_SERVER_WORKERS="${PHP_CLI_SERVER_WORKERS:-12}"
echo "[support] running on http://0.0.0.0:$PORT  (console: /admin/)"
exec php -d opcache.enable=1 -d opcache.enable_cli=1 -d opcache.validate_timestamps=1 -d opcache.revalidate_freq=2 \
  -d upload_max_filesize=8M -d post_max_size=10M -d memory_limit=128M -d max_execution_time=30 \
  -d display_errors=Off -d log_errors=On -d date.timezone=UTC \
  -S "0.0.0.0:$PORT" -t "$ROOT/public" "$ROOT/public/index.php"
