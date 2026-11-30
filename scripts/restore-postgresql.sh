#!/usr/bin/env bash
set -euo pipefail
umask 077
: "${PGHOST:?}" "${PGPORT:?}" "${PGUSER:?}" "${RESTORE_DB:?}" "${BACKUP_FILE:?}"
[[ "$RESTORE_DB" =~ ^rinconcito_restore_[a-zA-Z0-9_]+$ ]] || { echo 'Usar una BD nueva rinconcito_restore_*' >&2; exit 1; }
[[ -f "$BACKUP_FILE" && -f "$BACKUP_FILE.sha256" ]] || { echo 'Falta respaldo o checksum' >&2; exit 1; }
sha256sum --check "$BACKUP_FILE.sha256"
pg_restore --list "$BACKUP_FILE" >/dev/null
# createdb falla si existe: nunca reemplaza una base de datos.
createdb "$RESTORE_DB"
pg_restore --exit-on-error --no-owner --no-privileges --dbname="$RESTORE_DB" "$BACKUP_FILE"
echo "Restauración terminada en $RESTORE_DB; validar antes de cambiar la aplicación."
