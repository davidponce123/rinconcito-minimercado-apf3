# Rinconcito Minimercado — mejora integral APF3

Aplicación académica de ventas, pedidos, recepciones e inventario. Conserva el proyecto existente y sus datos históricos. Rama de trabajo: `feature/mejoras-proyecto-final`.

## Tecnologías

Java 25, Spring Boot 3.5.16, Spring MVC, Thymeleaf, PostgreSQL, JDBC/DAO y Maven. Sin Spring Security: sesiones HTTP, filtro de roles, CSRF y BCrypt independiente `at.favre.lib:bcrypt:0.10.2`.

- Apache POI 5.4.0: archivos XLSX reales.
- Commons Lang3 3.18.0: validación y normalización de textos.
- Guava 33.4.0-jre: precondiciones existentes.
- SLF4J/Logback: eventos y rotación; versión administrada por Spring Boot.
- Actuator/Micrometer: salud y métricas básicas.
- JUnit 5, Mockito, MockMvc y PostgreSQL aislado: pruebas.

Se actualizó Lang3 para corregir CVE-2025-48924; véase [aviso oficial Apache](https://svn.apache.org/repos/infra/websites/production/commons/content/proper/commons-lang/security.html). No se afirma ausencia de otras vulnerabilidades. `.github/dependabot.yml` prepara revisiones Maven; no se activó ningún servicio remoto ni se ejecutó un escáner CVE completo.

## Instalación local

Requisitos: JDK25, Maven, PostgreSQL activo (probado con 18) y una base creada. Copiar `.env.example` a `.env` si todavía no existe. **No se necesitan comandos SQL manuales.**

Antes de actualizar una base existente, crear un respaldo verificado. En Windows:

```powershell
.\scripts\backup-local.ps1 -VerifyRestore
```

Al arrancar, `DatabaseMigration` ejecuta el esquema base solo si la base es nueva, incorpora auditoría para las versiones de 14 tablas y aplica las mejoras antes de `InitialAdmin`. Una transacción y un bloqueo PostgreSQL impiden aplicaciones parciales o simultáneas. `schema_migration` conserva versiones y checksums; los siguientes arranques no repiten migraciones. También adopta bases ya migradas manualmente sin duplicar datos. Los scripts ya registrados no deben editarse en futuras versiones: añadir una nueva migración.

Configurar `.env`: `DB_URL` (JDBC PostgreSQL), `DB_USER`, `DB_PASSWORD`, `ADMIN_USER` y `ADMIN_PASSWORD` (12 caracteres mínimo, máximo 72 bytes UTF-8). No subir `.env`. Usar un usuario de aplicación con mínimo privilegio; no usar superusuario en despliegue.

```powershell
mvn spring-boot:run
```

Abrir `http://localhost:8080/login`. `PORT` cambia el puerto. `SESSION_COOKIE_SECURE=true` es obligatorio cuando se accede por HTTPS; dejar `false` solo en HTTP local. Sesiones de 30 minutos. Las cuentas deshabilitadas o con rol cambiado pierden acceso en su siguiente solicitud. Retirar variables de administrador inicial después del alta.

## Uso breve

1. Administrador: registrar proveedores por RUC/DNI/otro documento; buscar y seleccionar los existentes.
2. Crear productos/categorías. El mínimo individual vacío hereda categoría y luego 2 unidades. Configurarlo en **Productos → Configurar stock**.
3. Crear un pedido con varios productos, cantidades y costos; el stock todavía no cambia.
4. Abrir el pedido y registrar cantidades efectivamente recibidas. Se permiten cero y entregas parciales; nunca cantidades superiores a las pendientes. El código RIN es interno, no una guía SUNAT.
5. Cerrar como completo o incompleto. Para completar un pedido cerrado con faltantes, el administrador marca la autorización de recepción complementaria.
6. Cajero y administrador registran ventas; solo el administrador edita o anula movimientos indicando motivo. Se conservan historial y precios originales. Una corrección que deje stock negativo se rechaza.
7. Los mínimos generan alertas derivadas del stock, sin duplicados por recarga; al reponer desaparecen.
8. En **Reportes**, elegir tipo y fechas, revisar la tabla y descargar el mismo snapshot en Excel. Incluye inventario, ventas, baja rotación, pedidos y recepciones.
9. **Usuarios** permite crear, editar, deshabilitar y reactivar. No se puede quitar al último administrador activo.

Se conserva la recepción sin pedido para operaciones heredadas, ahora también con guía automática y protección frente a confirmaciones repetidas. El historial de ventas del cajero muestra sus propias operaciones; los reportes administrativos están restringidos.

## Arquitectura y estructura

`Vista → Controlador → Servicio → DAO → PostgreSQL`.

- `controller`: solicitudes, formularios y respuestas.
- `service`: reglas, cálculos exactos, coordinación y transacciones.
- `dao` y `dao/jdbc`: contratos existentes y persistencia parametrizada.
- `domain`: productos, líneas, identidad de sesión y stock.
- `security`: BCrypt y filtro de sesión/roles/CSRF.
- `config`: configuración y alta inicial.
- `resources/templates`, `static`, `db`: vistas, estilos/scripts y migración SQL.

La migración agrega pedido, detalle y ajustes (18 tablas de negocio y una tabla técnica de versiones). `v_stock` suma movimientos originales y correcciones; los documentos no se eliminan en cascada. Las anulaciones quedan auditadas. Las transacciones y bloqueos evitan sobreventa y recepción excesiva concurrente.

## Pruebas y empaquetado

```powershell
mvn test
mvn clean package
```

Sin `RINCONCITO_TEST_DB_URL`, los tests PostgreSQL se omiten explícitamente. Para ejecutar **toda la suite** en un clúster sintético local y obtener el JAR:

```powershell
.\scripts\pruebas-integracion.ps1 -JavaHome 'C:\ruta\jdk-25' -Maven 'C:\ruta\mvn.cmd'
```

El script necesita PostgreSQL18 (ruta configurable), rechaza un puerto ocupado y usa solo `127.0.0.1:55440/rinconcito_test_final`. Crea esquemas aleatorios, los elimina al terminar los tests y detiene su servidor. No usa `DB_URL` ni datos reales. Evidencia de ejecución local: `.local/final-build.log`; no se publica esa carpeta.

Artefacto: `target/rinconcito-apf3-0.3.0-SNAPSHOT.jar`. Las pruebas de flujos HTTP usan MockMvc con Thymeleaf y SQL reales; no equivalen a una prueba de navegador ni a aceptación del cliente.

## Operación, despliegue y documentación

- `GET /actuator/health`: salud básica pública, sin detalles de BD.
- `/actuator/metrics`: solo administrador.
- Logs: `logs/rinconcito.log`, rotación 10MB, 14 días, máximo 200MB.
- Backups Linux: `scripts/backup-postgresql.sh`; restauración a una base nueva con `scripts/restore-postgresql.sh`. No borran respaldos.
- [Operación y mantenimiento](docs/OPERACION_Y_MANTENIMIENTO.md): variables, Railway, monitorización, RPO/RTO, regla3-2-1 y cron de referencia.
- [Trazabilidad y sustentación](docs/MEJORAS_PROYECTO_FINAL.md): RF/CP, fases, decisiones, diagramas y riesgos.
- [Colección Postman](docs/rinconcito.postman_collection.json): solicitudes de aceptación con sesión y CSRF.
- [Validación final](docs/VALIDACION_FINAL.md): resultados de pruebas, navegador y respaldo/restauración.

Railway conserva compatibilidad con `PORT` y variables PostgreSQL; no se verificó una cuenta externa ni se desplegó. Antes de publicar: respaldar, ensayar migración, ejecutar pruebas, revisar secretos y aprobar el despliegue.

La documentación en `docs/docs` contiene material académico histórico; para el comportamiento actual prevalecen los documentos anteriores y el código. No se atribuye autoría manual de estos cambios asistidos a integrantes del equipo. Se conserva la atribución histórica del README original a David Ponce Sandoval como responsable de integración/documentación del proyecto base.
