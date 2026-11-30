#!/usr/bin/env bash
set -euo pipefail
umask 077
# Credenciales mediante PGPASSFILE (0600), nunca como argumento ni dentro del repositorio.
: "${PGHOST:?}" "${PGPORT:?}" "${PGUSER:?}" "${PGDATABASE:?}" "${BACKUP_DIR:?}"
[[ "$BACKUP_DIR" = /* ]] || { echo 'BACKUP_DIR debe ser absoluta' >&2; exit 1; }
mkdir -p -- "$BACKUP_DIR"
destination="$(realpath -- "$BACKUP_DIR")"
repository="$(cd -- "$(dirname -- "$0")/.." && pwd -P)"
case "$destination/" in "$repository/"*) echo 'No guardar datos reales dentro del repositorio' >&2; exit 1;; esac
file="$destination/rinconcito-$(date -u +%Y%m%dT%H%M%SZ)-$$.dump"
pg_dump --format=custom --no-owner --no-privileges --file="$file.partial"
pg_restore --list "$file.partial" >/dev/null
mv -- "$file.partial" "$file"
sha256sum "$file" > "$file.sha256"
echo "Respaldo creado: $file"
# No se eliminan copias automáticamente. Revisar retención solo tras comprobar copia externa/restauración.
