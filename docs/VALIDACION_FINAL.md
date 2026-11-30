# Validación local — 28 de noviembre de 2026

Implementación comprobada en `feature/mejoras-proyecto-final`, sin commit, push, merge ni despliegue.

| Comprobación ejecutada | Resultado |
| --- | --- |
| `mvn test` con PostgreSQL aislado | 123 pruebas aprobadas, ninguna omitida; posteriormente se añadió la regresión de datos visibles del panel y reportes. |
| `mvn clean package` final | **133 pruebas, 0 fallos, 0 errores, 0 omitidas; BUILD SUCCESS**. Log `.local/final-build.log`, 14:55:42 de Lima. |
| Empaquetado después del ajuste CSS móvil | `mvn -DskipTests package`, BUILD SUCCESS. Sin cambios de lógica posteriores a la suite completa. |
| `mvn spring-boot:run` y `.env` real | Arranque local en puerto 8080 y autenticación correcta. Los diez módulos administrativos respondieron HTTP 200. Migración automática antes de InitialAdmin, sin comandos SQL manuales. |
| Migraciones PostgreSQL | Base nueva, versión de 14 tablas, adopción de migración manual, reinicio, arranques concurrentes, protección de checksum y reversión íntegra ante error. |
| Respaldo local previo | `pg_dump -Fc`, checksum y restauración real en otra base, antes de migrar la base original. Copia fuera del repositorio en `Documents/Rinconcito-respaldos/rinconcito-20261128-131300.dump`; punto restaurado `rinconcito_restore_20261128131301`. |
| Conservación de la base real | Se mantuvieron el usuario existente y los conteos previos de productos/ventas. Tres versiones registradas, sin duplicación al reiniciar. Las operaciones de ensayo se hicieron en un clon separado. |
| Navegador: administrador | Alta de categoría/producto/proveedor, búsqueda de proveedor, precio, deshabilitación/reactivación, mínimos por categoría/producto; pedido de 13 × 1.50 = 19.50; recepción 5 + 8 complementaria; edición 8 → 7 y anulación; ingreso sin pedido de 10; venta de 3, edición a 2 y anulación. Edición/deshabilitación/reactivación de cajero. |
| Navegador: cajero | Inicio/cierre de sesión, menú restringido, venta de 13 por S/ 52.00, historial propio, inventario de 2 y alerta en el mínimo; rechazo de sobreventa y de acceso directo a Usuarios/edición de venta. |
| Usuarios y seguridad | Alta de cuenta sintética por formulario HTTP con CSRF; sesiones, roles, CSRF, desactivación, BCrypt y último administrador cubiertos por pruebas. Sin Spring Security. Las pruebas de navegador no cambiaron contraseñas reales. |
| Reportes | Cinco vistas previas con datos reales comprobadas. Excel descargado desde navegador, abierto como XLSX y contrastado: YAPE y valor numérico 52. El panel excluye anuladas y las celdas de reportes ya no quedan vacías. |
| Baja rotación | Escenario sintético de 45 días, 4 unidades y valor 20; decisión registrada desde navegador y confirmada en SQL. |
| Persistencia | Después de detener y reiniciar el proceso, continuaron las dos ventas (una anulada), stock de 2 y las tres versiones de esquema. PostgreSQL confirmó 4 ajustes y 18 eventos de auditoría. |
| Interfaz | Paleta clara y logotipo conservados, iconos SVG, menú activo, modo oscuro persistente tras recarga, ojo de contraseña sin envío del formulario. Vista estrecha de 390 px comprobada sin desbordamiento general; tablas con desplazamiento propio. Página de acceso denegado integrada al tema. |
| Preparación Git | `.env`, `.local`, logs, artefactos y respaldos excluidos; sin credenciales locales en archivos publicables; `git diff --check` sin errores. |

El JAR está en `target/rinconcito-apf3-0.3.0-SNAPSHOT.jar`. Logs y datos sintéticos están excluidos de Git. Se detuvieron los servidores de aplicación iniciados para las verificaciones; PostgreSQL local permanece disponible.

Para producción: **respaldar y ensayar restauración antes de actualizar**, comprobar permisos del usuario de BD para crear/alterar el esquema y las variables `DB_URL`, `DB_USER`, `DB_PASSWORD`, `PORT` y `SESSION_COOKIE_SECURE`. El arranque realiza las migraciones; no ejecutarlas manualmente. Ver [Operación y mantenimiento](OPERACION_Y_MANTENIMIENTO.md). Railway no fue modificado ni probado remotamente. Postman quedó preparado, sin ejecución desde su cliente; no se realizó prueba de carga ni escaneo integral de vulnerabilidades.
## Eliminación administrativa verificada

- Productos: confirmación previa; eliminación transaccional si no hay referencias y desactivación si existe historial de ventas, pedidos, recepciones, movimientos, ajustes o baja rotación. Auditoría del administrador responsable.
- Ventas y recepciones: anulación con confirmación y motivo; conserva los documentos y compensa el stock. Rechaza retirar unidades ya consumidas y evita duplicar ajustes por solicitudes repetidas.
- Nueve casos adicionales de integración con PostgreSQL: eliminación sin historial, seis tipos de referencias, prohibición al cajero incluso mediante POST con CSRF válido y anulación con conservación del historial. Suite completa: 133 aprobadas.
- Navegador sobre el clon local: cancelar la confirmación deja el producto activo; aceptarla desactiva el producto con historial. Anular ingreso de 10 con stock 2 fue rechazado. Anular venta de 13 y luego ese ingreso dejó stock 5. PostgreSQL confirmó ajustes +13/−10, seis movimientos originales conservados y las tres auditorías del administrador.
- Cajero: sin acceso a Productos ni acciones de edición/anulación; accesos directos rechazados. Eliminación física del producto sin referencias cubierta por integración HTTP/SQL; en navegador se comprobó la rama de desactivación.
- Sin cambios adicionales de esquema, dependencias, Spring Security, commit, push o Railway. La base original no recibió datos de ensayo.

## Excel sin Fontconfig — 29 de noviembre de 2026

Los cinco reportes comparten `ReportsController`: anchos definidos con `setColumnWidth`, tablas nativas de Excel con autofiltros, encabezado inmovilizado, filas alternadas y totales separados. Se conservaron datos, fechas, importes y cálculo de totales. No quedan llamadas a `autoSizeColumn` en producción.

Verificación Windows: `mvn -Dtest=ExcelTableTest,ReportsControllerTest,ReportsPreviewControllerTest -Djava.awt.headless=true package`: **19 pruebas aprobadas**, sin errores ni omitidas, JAR generado. Incluye reapertura XLSX de todos los tipos, alias y reportes vacíos, con las mediciones `SheetUtil` bloqueadas para detectar dependencia de fuentes. No se accedió a PostgreSQL. No hay Linux/WSL ni Docker disponibles: queda pendiente la ejecución nativa en Linux sin fuentes; no confundir la simulación con una prueba en Railway. No se usó Python ni se desplegó.

## Búsquedas y ventas — 30 de noviembre de 2026

- Nueva venta busca por nombre desde tres caracteres, espera 300 ms entre consultas y descarta respuestas anteriores. Devuelve hasta 20 productos activos con stock, precio y categoría; cada línea mantiene su selección independiente.
- Productos filtra por nombre/categoría con 25 filas por página. Ventas filtra por producto/categoría/fecha con 25 ventas por página y conserva el alcance del cajero (solo sus ventas). Los totales corresponden al documento completo, aunque el filtro coincida con una sola línea.
- Reportes aplica nombre/categoría en SQL y conserva fechas, totales y exportación del mismo resultado de la vista previa. Máximo 10 000 filas por consulta: si excede, solicita filtros más precisos sin entregar un Excel truncado. Este límite no restringe cuántos productos o ventas se pueden registrar.
- «Anular venta» aparece en la primera columna del historial y del reporte de ventas para ADMIN; «Anular movimiento» aparece en recepciones del reporte. Abre el detalle que exige motivo y confirmación, conserva auditoría y compensa stock. Cajero no tiene estas acciones ni acceso directo.
- `mvn clean package`: **146 pruebas aprobadas, cero fallos/errores/omitidas**, incluidas consultas sobre 5 000 productos y 5 000 ventas, paginación, filtro combinado, rango de fechas, permisos y rechazo de reportes de más de 10 000 filas. Es un ensayo local de volumen; no determina una capacidad máxima ni simula usuarios concurrentes en Railway.
- Navegador con ambos roles: «le» no busca, «lec» devuelve Gloria/Cartavio con precios y stock; dos líneas crean venta de S/ 13.50; filtros en catálogo/historial/reportes; anulación desde reporte y auditoría. PostgreSQL confirmó +2/+1 por anulación, venta original ANULADA; nueva venta del cajero VIGENTE y stock 9/10 después de reiniciar. Controles del historial alineados y acciones administrativas visibles.
- Se conservan LF en `migracion_mejoras_final.sql` mediante `.gitattributes`: el checkout de Windows había cambiado únicamente sus saltos de línea y disparado la protección de checksum. Sin cambios en SQL ni versiones, sin modificar la base original. Empaquetado final posterior a CSS: BUILD SUCCESS. No Python, dependencias nuevas, commit, push o despliegue.

## Corrección del buscador único — 30 de noviembre de 2026

Sustituye la presentación anterior: Ventas abre Nueva venta y muestra el historial compacto debajo, con filtros desplegables. Producto es un único campo con sugerencias desde tres letras, selección con ratón/flechas/Enter, precio y stock; no permite confirmar texto sin seleccionar un resultado. Los productos activos sin stock aparecen deshabilitados y los disponibles tienen prioridad. Ruta de consulta y versiones de recursos explícitas evitan rutas relativas incorrectas y recursos anteriores en caché. Producto y Cantidad alineados; permisos, CSRF y transacciones conservados.

Validación: `mvn clean package`, 147 pruebas aprobadas (0 fallos, errores u omitidas), incluido volumen de 5 000 registros y vista para ambos roles. Navegador local: búsqueda desde tres letras, selección por clic/teclado en líneas independientes, validación de selección, venta #5 de dos productos por S/ 13.50 visible inmediatamente en el historial; cajero sin acciones administrativas y acceso directo rechazado. PostgreSQL del clon confirmó venta VIGENTE y stock 7/9; persistencia comprobada tras reiniciar. Alineación revisada visualmente y empaquetado final exitoso después del ajuste CSS. Base original intacta; sin nuevas dependencias, Python, commit, push ni despliegue. La comprobación remota en Railway corresponde a la publicación posterior del usuario.

## Búsqueda remota y ensayo de escala — 30 de noviembre de 2026

Esta actualización sustituye el umbral de tres letras: **dos caracteres, debounce de 240 ms, cancelación por línea y máximo 20 productos activos**. El endpoint `/api/products/search` pasa por `ProductLookupController`, `ProductLookupService` y `SearchDao` con parámetros JDBC; `/sales/products` queda como alias compatible. `SessionFilter` permite la consulta solo a ADMIN/CAJERO activos y autenticados. Nueva venta no invoca `products.all()`; conserva el formulario único, historial inferior, requestId, CSRF, stock, precios históricos y transacciones. Añadir una línea limpia selección/resultados y quitarla cancela su solicitud. Se reutilizan las variables CSS actuales para ambos temas, sin incorporar el CSS blanco fijo ni Spring Security del ZIP.

La consulta limita primero los candidatos y calcula el stock de esos 20, conservando `v_stock` y sus ajustes. La nueva migración automática **4** añade únicamente un índice parcial de ordenación de productos activos. No se ejecutó ni incorporó la antigua `MIGRACION_ESCALA_1M.sql`: su proyección/triggers de stock no contemplan los ajustes actuales. No se modificaron los tres scripts ya aplicados. Antes de publicar: respaldo restaurable de producción y ventana de actualización; crear el índice puede bloquear escrituras durante su construcción. No necesita extensiones PostgreSQL ni nuevas variables/dependencias. Los scripts de estrés nunca deben ejecutarse en Railway.

### Medición local reproducible

Windows, Java 25, PostgreSQL 18, equipo con aproximadamente 16 GiB RAM (2.9 GiB libres al comenzar). Base aislada `rinconcito_test_final`, esquema aleatorio `stress_*` eliminado al terminar. Carga incremental de productos e inventarios, consultas JDBC a través del servicio real. Siete muestras por búsqueda después de un calentamiento; tiempos en ms, sin incluir HTTP, renderizado ni los 240 ms de espera del navegador. No representan un SLA ni el máximo de capacidad del servidor.

| Productos | Buscar «le»: mediana / máximo | Sin coincidencias: mediana / máximo | 4 clientes, búsqueda + venta: mediana / máximo | Tablas e índices MiB |
| ---: | ---: | ---: | ---: | ---: |
| 1 000 | 1.55 / 1.69 | 0.49 / 0.64 | 9.58 / 119.81 | 1.0 |
| 10 000 | 4.63 / 5.81 | 3.19 / 3.71 | 17.51 / 26.84 | 3.5 |
| 100 000 | 45.30 / 48.46 | 25.77 / 29.31 | 90.44 / 121.02 | 28.0 |
| 1 000 000 | 408.64 / 414.57 | 594.54 / 633.30 | 576.53 / 610.85 | 273.5 |

También se probaron términos selectivos, subcadenas y caracteres SQL tratados literalmente. A un millón, la búsqueda selectiva más lenta observada fue 683.84 ms. El índice ayuda a ordenar, pero `ILIKE '%texto%'` aún puede recorrer muchos registros: no se promete búsqueda constante ni carga concurrente ilimitada. Se midieron 36 ventas reales por servicios transaccionales, incluidos 8 trabajos con 4 hilos por volumen, cuatro reintentos con requestId sin duplicados y stock final 40 desde 80 unidades. Nueva conexión confirmó persistencia y precio histórico. Registro de venta + reintento a un millón: 4.74 ms (una muestra). Heap Java usado observado 44.0–52.8 MiB, comprometido 68 MiB: no es RSS total ni pico de PostgreSQL/SO. CSV y planes EXPLAIN locales ignorados en `.local/escala-resultados.csv` y `.local/escala-plan-*.txt`.

Reproducir el ensayo optativo con PowerShell (JDK/Maven configurados):

```powershell
./scripts/pruebas-integracion.ps1 -MavenGoals @('test','-Dtest=ProductScaleIntegrationTest','-Drinconcito.stress=true')
```

El ejecutor inicia su propio clúster local y no lee `.env`. `GENERAR_DATOS_STRESS_1M_SOLO_PRUEBAS.sql` valida base `rinconcito_test_*`, esquema `stress_*` y volumen permitido; `PERFILAR_CONSULTAS.sql` contiene EXPLAIN de lectura. El demo de 1 000 productos conserva su comportamiento y ahora rechaza bases fuera del prefijo de pruebas.

Navegador con `mvn spring-boot:run`, clon local: búsqueda desde dos letras, clic/teclado, líneas independientes, clonación limpia, quitar línea y rechazo de texto no seleccionado; ADMIN y CAJERO, modo claro/oscuro. Venta #6 de dos líneas por S/ 9.00 guardada; PostgreSQL confirmó estado VIGENTE y existencias 6/8. Base original y producción intactas. Sin commit, push o despliegue.

Resultado final: `mvn clean package` **BUILD SUCCESS**, 152 pruebas aprobadas y 1 ensayo optativo omitido en la regresión habitual; ese ensayo de escala se ejecutó por separado y aprobó junto con las 4 pruebas de SessionFilter. Total: **153 casos distintos verificados**, sin fallos pendientes. Incluye regresión de Excel, migraciones nuevas/existentes, edición/anulación, permisos, duplicados y stock. El volumen de ventas del ensayo de catálogo fue 36; la regresión adicional conserva el escenario de 5 000 ventas. No se probó un millón de ventas ni la capacidad de todos los módulos con un millón de registros.
