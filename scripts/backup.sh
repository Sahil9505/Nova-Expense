#!/usr/bin/env bash
set -euo pipefail

# Backup script for Nova PostgreSQL database and receipt files.
# Usage:
#   DATABASE_URL="postgres://..." NOVA_RECEIPT_DIR="/data/receipts" ./scripts/backup.sh
# Or for local Docker Compose:
#   ./scripts/backup.sh

BACKUP_DIR="${BACKUP_DIR:-./backups}"
TIMESTAMP="$(date +%Y%m%d_%H%M%S)"
mkdir -p "$BACKUP_DIR"

if [ -n "${DATABASE_URL:-}" ]; then
  echo "Backing up PostgreSQL from DATABASE_URL..."
  pg_dump "$DATABASE_URL" -Fc > "$BACKUP_DIR/nova_db_${TIMESTAMP}.dump"
elif docker ps --format '{{.Names}}' | grep -q '^nova-postgres$'; then
  echo "Backing up PostgreSQL from nova-postgres container..."
  docker exec -t nova-postgres sh -c 'pg_dump -U "${POSTGRES_USER:-nova}" -d "${POSTGRES_DB:-nova}" -Fc' > "$BACKUP_DIR/nova_db_${TIMESTAMP}.dump"
else
  echo "error: set DATABASE_URL or ensure nova-postgres container is running." >&2
  exit 1
fi

RECEIPT_DIR="${NOVA_RECEIPT_DIR:-./backend/data/receipts}"
if [ -d "$RECEIPT_DIR" ]; then
  echo "Backing up receipts from $RECEIPT_DIR..."
  tar -czf "$BACKUP_DIR/nova_receipts_${TIMESTAMP}.tar.gz" -C "$(dirname "$RECEIPT_DIR")" "$(basename "$RECEIPT_DIR")"
elif docker volume ls --format '{{.Name}}' | grep -q 'nova-receipts'; then
  echo "Backing up receipts from Docker volume nova-receipts..."
  docker run --rm -v nova-receipts:/data:ro -v "$(cd "$BACKUP_DIR" && pwd)":/backup alpine \
    tar -czf "/backup/nova_receipts_${TIMESTAMP}.tar.gz" -C /data .
else
  echo "warning: no receipt directory or nova-receipts volume found; skipping receipt backup."
fi

echo "Backup complete in $BACKUP_DIR (timestamp: $TIMESTAMP)."
