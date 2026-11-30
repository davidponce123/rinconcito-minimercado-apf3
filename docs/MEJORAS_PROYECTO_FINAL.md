# Mejora integral — Rinconcito Minimercado

## Alcance y control de cambios

Trabajo aprobado por el usuario sobre `feature/mejoras-proyecto-final`, base `85644e6`.
Se conserva Java 25, Spring Boot, MVC, Thymeleaf, PostgreSQL y JDBC/DAO. Spring Security
se sustituye por sesiones HTTP, filtro de autorización, token CSRF y BCrypt independiente.
No hay microservicios ni migración de motor. No se publica ni despliega desde esta entrega.

La auditoría inicial obtuvo 82 pruebas aprobadas y 11 de PostgreSQL omitidas. La suite de
integración actual crea esquemas aleatorios exclusivamente en una base local cuyo nombre
debe comenzar por `rinconcito_test_`. El script de pruebas inicia un clúster independiente.

## Entregables por fase (EDT)

| Fase | Entregable | Verificación |
|---|---|---|
| 1 | Auditoría y línea base | Maven, esquema, rutas, permisos y dependencias |
| 2 | Sesiones, roles, CSRF y BCrypt | `SessionFilterTest`, `PasswordHasherTest`, `LoginControllerTest` |
| 3 | Favicon, navegación y proveedores | Plantillas renderizadas y validaciones de identificación |
| 4 | Pedidos con costos históricos | Total exacto, stock sin cambios, identificación única |
| 5 | Recepciones parciales y complementarias | 13 → 5 + 8; repetición; exceso; faltantes |
| 6 | Ediciones/anulaciones | Ajustes de stock, precios históricos, auditoría y rechazo de saldo negativo |
| 7 | Configuración y alertas | Prioridad producto/categoría/2; retirada tras reposición |
| 8 | Usuarios y Excel | Último administrador, permisos, datos compartidos con vista previa |
| 9 | Regresión y aceptación | Suite completa con PostgreSQL y MockMvc |
| 10 | Operación y entrega | Respaldo, restauración, salud, documentación y JAR |

Orden de ejecución: las fases 2–8 dependen de la auditoría; 5 depende de 4; 6 de 5;
9 valida el conjunto; 10 cierra la entrega. Es una secuencia de trabajo, no una estimación
de horas ni evidencia de aceptación de usuarios reales.

## Requerimientos y trazabilidad

Todos los RF solicitados se consideran **Must** (MoSCoW). No se agregan reglas financieras.
La validación de RUC/DNI comprueba formato, no existencia ni situación tributaria ante SUNAT.
Los proveedores históricos sin documento conservan sus datos; no se inventan identificadores.

| RF | Clases / recursos principales | Tecnología / semana | Prueba |
|---|---|---|---|
| 01 Favicon | `static/favicon.svg`, plantillas | SVG/Thymeleaf, S7 | `healthDoesNotExposeDatabaseDetailsAndFaviconIsPublic` |
| 02 Navegación | `sidebar.html`, `app.js`, `SessionFilter` | HTML/JS/servlet, S7/S14 | `ApplicationFlowIntegrationTest` y verificación visual |
| 03 Ventas | `SalesService`, `SaleSubmissionService`, `MovementService` | JDBC/transacciones, S9/S13 | venta concurrente, edición/anulación, envío repetido |
| 04 Proveedores | `AdministrationService`, `AdminDao`, `suppliers.html` | SQL parametrizado, S6/S9 | duplicados y texto tratado como dato |
| 05 Pedidos | `PurchaseService`, `PurchaseDao`, `OrderLine` | BigDecimal/DAO, S5/S6/S9 | `PurchaseRulesTest`, pedido sin stock |
| 06 Recepciones | `PurchaseService`, `ReceivingService`, `MovementService` | Bloqueos/transacciones, S5/S9 | parcial/completa/faltante/exceso/reintento |
| 07 Reportes | `ReportService`, `ReportDao`, controladores de reportes | Apache POI, S7/S10 | XLSX real, fechas, total, snapshot |
| 08 Usuarios | `AdministrationService`, `AdminDao`, `users.html` | BCrypt/sesiones, S9/S14 | último administrador y revocación |
| 09 Alertas | `Stock`, `JdbcInventoryDao`, dashboard/inventario | Vista SQL, S6/S7 | límites y reposición |
| 10 Mínimos | `StockSettingsController`, `AdministrationService`, `v_stock` | SQL/Thymeleaf, S6/S9 | producto > categoría > 2 |

## Casos de aceptación

| CP | Escenario verificable | Prueba automatizada relacionada |
|---|---|---|
| 01–02 | Dadas credenciales válidas/incorrectas, al ingresar se permite/rechaza la sesión | `LoginControllerTest` |
| 03–04 | Dado un cajero, al pedir Usuarios o editar una venta se devuelve 403 | `SessionFilterTest`, flujo completo |
| 05 | Dadas 5 unidades a 1.50, al calcular resulta 7.50 | `PurchaseRulesTest` |
| 06–08 | Dado pedido de 13, al registrar no cambia stock; recibir 5 deja 8; recibir 8 completa | integración inventario |
| 09–11 | Dada recepción cero/excesiva/repetida, queda faltante/se rechaza/no duplica | integración inventario |
| 12–16 | Dado mínimo 2, stock 3 no alerta; 2/1/0 alerta; reponer elimina alerta | `StockTest` e integración |
| 17 | Dada configuración individual, prevalece sobre categoría y general | integración inventario |
| 18 | Dada vista previa, al descargar se obtiene XLSX con sus mismos datos | `ReportsControllerTest` |
| 19–21 | Duplicado proveedor, venta sin stock, corrección de movimientos | integración inventario y servicios |
| 22 | Dado el último administrador, deshabilitar o degradar se rechaza | integración inventario |
| 23–24 | Sin sesión se redirige; entradas de texto se escapan y SQL se parametriza | filtro y flujo completo con `<script>` sintético |

Se usa AAA en las pruebas. El ciclo rojo/verde está acreditado por la creación inicial de
`PasswordHasherTest` (falló por clase inexistente) y su implementación posterior. No se
atribuye TDD histórico a todo el repositorio ni se confunde MockMvc con un navegador real.

## Modelo y procesos vigentes

El esquema base conserva 15 tablas. La migración agrega `pedido`, `detalle_pedido` y
`ajuste_inventario`: 18 tablas de negocio, una tabla técnica de versiones y dos vistas. La secuencia `guia_interna_seq` genera códigos
RIN; los saltos de secuencia tras un rollback son normales y no representan datos perdidos.

```mermaid
erDiagram
  proveedor ||--o{ pedido : recibe
  usuario ||--o{ pedido : registra
  pedido ||--|{ detalle_pedido : contiene
  producto ||--o{ detalle_pedido : solicitado
  pedido o|--o{ ingreso_mercaderia : entrega
  ingreso_mercaderia ||--o{ detalle_ingreso : lotes
  producto ||--o{ movimiento_inventario : movimientos_originales
  producto ||--o{ ajuste_inventario : correcciones
  usuario ||--o{ auditoria_cambio : responsable
```

Vista → controlador → servicio → DAO → PostgreSQL. Los modelos representan identidad,
líneas y stock. Las transacciones pertenecen a servicios; los DAO usan `JdbcTemplate` con
parámetros, que crea sentencias preparadas. No hay consultas SQL dentro de las vistas.

Proceso de compra (descripción BPMN): inicio por administrador → seleccionar proveedor →
registrar pedido → recibir mercadería → compuerta exclusiva «¿todo recibido?» → completo
o incompleto. Un pedido cerrado incompleto requiere autorización explícita del administrador
para una recepción complementaria. El proveedor y el administrador son participantes; la
confirmación de recepción es la actividad que genera stock. No se instala motor BPMN.

Proceso de venta: cajero/administrador → seleccionar productos → validar sesión y stock →
confirmar en una transacción → registrar salida → fin. Si falta stock, se rechaza sin escrituras.

## Decisiones de conservación

- Los mínimos ya guardados son individuales; vacío significa heredar categoría y luego 2.
- Los importes de líneas existentes mantienen el precio/costo histórico al editar cantidades.
- Una línea retirada por edición conserva su registro con cantidad cero; auditoría guarda
  la fotografía anterior. Una anulación conserva el documento y sus detalles.
- Los movimientos originales no se borran: `ajuste_inventario` guarda diferencias firmadas
  con usuario y motivo. `v_stock` suma originales y ajustes.
- Las recepciones sin pedido se conservan por compatibilidad con la funcionalidad anterior.
- El rol vigente en `usuario` autoriza; los perfiles históricos no otorgan permisos por sí solos.
- La vista previa mantiene un snapshot por sesión; generar otro reemplaza el anterior y
  una descarga antigua pide regenerar la vista. No se afirma sincronización con cambios posteriores.

## Riesgos y control

| Riesgo | Medida |
|---|---|
| Datos reales durante migración | Respaldo, ensayo en restauración, migración transaccional automática antes de InitialAdmin |
| Sobreventa / recepción duplicada | Bloqueos de inventario/pedido, token único y transacción |
| Cancelar unidades ya vendidas | Rechazar si el ajuste deja stock negativo |
| Pérdida de protección al retirar Security | Filtro propio probado, CSRF en login/logout y mutaciones, roles backend |
| Dependencias vulnerables | Dependabot configurado; revisión antes de actualizar; sin afirmar ausencia de CVE |
| Crecimiento de reportes | Snapshot en memoria: medir consumo con volumen real antes de ampliar despliegue |

## Sustentación breve

MVC separa presentación y recepción HTTP; DAO concentra persistencia. Los servicios
separan autenticación, compras, movimientos y administración (SRP). Se inyectan dependencias
por constructor y se reutilizan contratos DAO existentes; no se crean capas sin propósito.
BigDecimal evita sumar dinero en punto flotante; POI recibe números solo al escribir celdas.
Guava y Commons Lang validan entradas; SLF4J/Logback registra operaciones y rota archivos.
Los tests verifican reglas, límites, autorizaciones y rollback real. Actuator expone salud
sin detalles y las métricas quedan reservadas al administrador. Las copias se restauran
en otra base antes de considerar recuperable un respaldo.

Mensajes de commit propuestos: `feat: sustituir seguridad por sesiones y csrf`,
`feat: integrar pedidos y recepciones parciales`, `feat: auditar ajustes y administrar stock`,
`fix: unificar vista previa y exportacion xlsx`, `test: validar flujos con PostgreSQL`,
`docs: documentar operacion y recuperacion`. No se crean commits automáticamente.
