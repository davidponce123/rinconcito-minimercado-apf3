# Operación y mantenimiento

## Instalación y actualización de datos

El arranque aplica las migraciones mediante JDBC, antes de InitialAdmin y de atender peticiones. No ejecutar SQL manualmente. En una base nueva crea el esquema base; en bases de 14/15 tablas conserva los registros e incorpora las mejoras. En una base migrada previamente adopta el esquema sin duplicar tablas o registros. La tabla `schema_migration` registra versión y checksum. Un bloqueo transaccional serializa arranques simultáneos; cualquier fallo revierte el conjunto y detiene el arranque. Revisar el SQLState y la causa en el log antes de reintentar.

Antes de actualizar producción: detener escrituras, generar `pg_dump -Fc`, verificar restauración en otra base y conservar el artefacto anterior. En Windows local, `scripts/backup-local.ps1 -VerifyRestore` lee `.env` sin mostrar secretos y guarda la copia fuera del repositorio. No usa ni modifica Railway. No cargar datos demo sobre información real.

Ensayar en una restauración aislada, verificar conteos de tablas existentes, sumas de
stock y precios históricos antes/después. Conservar el respaldo y el JAR anterior.
Si falla la transacción, investigar antes de reintentar. Si la aplicación falla tras
una migración ya confirmada, detener escrituras y evaluar restauración en una base nueva;
no revertir columnas borrando datos. El esquema anterior no entiende ajustes nuevos.

## Variables y despliegue

`DB_URL` debe ser JDBC PostgreSQL; `DB_USER`/`DB_PASSWORD` pertenecen a una cuenta de
aplicación, sin privilegios de superusuario. Como el arranque migra con esa misma conexión, durante la actualización debe ser propietaria de las tablas que altera y tener permiso CREATE en el esquema. No basta un rol con solo SELECT/INSERT/UPDATE. Revisar estos permisos y el esquema configurado antes de actualizar Railway; no conceder privilegios globales de superusuario.
`ADMIN_USER`/`ADMIN_PASSWORD` crean el primer administrador; retirar estas variables
después del alta. Configurar `SESSION_COOKIE_SECURE=true` cuando el acceso use HTTPS.
`PORT` conserva compatibilidad con Railway. `LOG_FILE` permite elegir un volumen de logs.

Comando de arranque: `java -jar target/rinconcito-apf3-0.3.0-SNAPSHOT.jar` con Java25.
No se encontró configuración Railway versionada ni se inspeccionó una cuenta de Railway.
Su configuración real, volumen persistente y tarea externa de backup se deben comprobar
antes de publicar; no se desplegó ni se programó ninguna tarea remota.

## Monitoreo propuesto

| Señal / métrica | Herramienta | Frecuencia | Umbral propuesto | Responsable / acción |
|---|---|---|---|---|
| Disponibilidad | `GET /actuator/health`, Uptime Kuma externo opcional | 1 min | 2 fallos consecutivos | Operador: revisar proceso/BD y recuperar |
| Latencia | Actuator `http.server.requests` | 5 min | p95 > 2 s sostenido | Desarrollo: revisar consultas/volumen |
| Tráfico y errores | Actuator y Logback | 5 min | 5xx > 1% durante 5 min | Desarrollo: correlacionar hora y operación |
| CPU/memoria | Métricas JVM/proceso, panel de plataforma | 5 min | >80% sostenido | Operador: revisar capacidad |
| Disco | Métricas del host/volumen | Diario | Libre <20% | Operador: revisar logs/copias sin borrar a ciegas |
| Conexiones BD | Hikari / PostgreSQL | 5 min | Pool ocupado persistentemente | Desarrollo: revisar bloqueos y duración |
| Respaldos | Log y checksum de backup | Diario | Última copia >24h | Operador: reejecutar y comprobar copia externa |

Solo salud básica es pública; `/actuator/metrics` exige ADMIN. No exponer configuración,
heapdump ni endpoints administrativos adicionales. Los logs tienen fecha, clase y operación;
los diagnósticos controlados incluyen SQLState y causa primaria, sin parámetros ni DETAIL con valores. No habilitar logs de parámetros o contraseñas. Rotación: 10 MB por archivo, 14 días, máximo 200 MB.
Los logs permiten seguir IDs de documentos; no se afirma tracing distribuido ni dashboards
Grafana instalados. Las alertas comerciales de stock son independientes de estas señales.

## Respaldos y recuperación

- Propuesta: copia completa diaria con `pg_dump -Fc`, retención diaria 14 días y semanal
  8 semanas; aprobar la política según espacio y criticidad reales.
- RPO propuesto: 24 horas. RTO objetivo: 4 horas, pendiente de medición con datos reales.
- Regla 3-2-1: datos operativos, copia en otro almacenamiento y copia externa cifrada.
- Proteger `.pgpass`/`PGPASSFILE` con permisos 0600; no pasar contraseñas en cron ni Git.
- `scripts/backup-postgresql.sh` crea archivo, valida catálogo y checksum. No elimina copias.
- `scripts/restore-postgresql.sh` exige `rinconcito_restore_*` y crea una base nueva;
  falla si ya existe. Verificar conteos, stock, acceso y reportes antes de cambiar conexión.
- Restauración de ensayo mensual. Registrar duración, versión de PostgreSQL y resultado.
- Incremental/diferencial: `pg_dump` no los realiza. Para RPO menor, evaluar archivado WAL
  y backups físicos con almacenamiento externo antes de aprobar otra configuración.

Cron de referencia Linux (no instalado):

```cron
# El archivo de entorno debe tener permisos 0600 y no pertenecer al repositorio.
0 2 * * * /bin/bash -c 'set -a; source /etc/rinconcito/backup.env; set +a; /opt/rinconcito/scripts/backup-postgresql.sh' >> /var/log/rinconcito-backup.log 2>&1
```

Si el servicio Railway no ejecuta cron, usar un servicio programado independiente con
acceso autorizado a PostgreSQL y almacenamiento externo. Requiere aprobación antes de configurarlo.

## Rutinas

Diario: salud, errores y backup. Semanal: capacidad, alertas de dependencias y retención
propuesta; solo eliminar copias después de verificar recuperación y otra copia disponible.
Mensual: restauración, roles activos y cambios pendientes. Antes de cada actualización:
revisar compatibilidad, ejecutar la suite completa y empaquetar; conservar rollback.
Mantenimiento correctivo: fallos; preventivo: pruebas/backup; adaptativo: cambios de entorno;
perfectivo: mejoras de UX verificadas. No confundir estas categorías con funcionalidades nuevas.
