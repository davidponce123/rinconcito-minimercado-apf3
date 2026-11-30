-- Evidencia de rendimiento del módulo Inventario (ejecutar en una base de PRUEBAS con ~1 000 000 de productos).
-- Uso: psql -d rinconcito_test_xxx -f scripts/sql/PERFILAR_INVENTARIO_EXPLAIN.sql
-- Requiere la migración 6 (migracion_rendimiento_inventario.sql).

-- 1) Indicadores (antes ~6-13 s: agregaba todos los movimientos; ahora lee inventario_saldo).
EXPLAIN (ANALYZE, BUFFERS)
SELECT count(*) AS registrados,
       count(*) FILTER (WHERE stock_actual>stock_minimo) AS normal,
       count(*) FILTER (WHERE stock_actual>0 AND stock_actual<=stock_minimo) AS bajo,
       count(*) FILTER (WHERE stock_actual=0) AS agotado
FROM v_stock;

-- 2) Existencias, página profunda (recorrido solo de índice para saltar filas).
EXPLAIN (ANALYZE, BUFFERS)
WITH pagina AS MATERIALIZED (
  SELECT p.id_producto FROM producto p WHERE TRUE ORDER BY p.id_producto LIMIT 26 OFFSET 999000)
SELECT p.id_producto AS id,p.nombre,p.estado,p.precio,c.nombre AS categoria,
       s.stock_actual AS stock,s.stock_minimo AS minimo
FROM pagina JOIN producto p USING(id_producto) JOIN categoria c USING(id_categoria)
JOIN v_stock s USING(id_producto) ORDER BY p.id_producto;

-- 3) Historial de movimientos: cada origen se recorre por su índice de fecha con LIMIT propio.
EXPLAIN (ANALYZE, BUFFERS)
WITH h AS (
 (SELECT 'M'::text AS origen,m.id_movimiento AS id,m.fecha,m.id_producto,m.id_usuario,m.tipo::text AS tipo,
   CASE WHEN m.tipo='ENTRADA' THEN m.cantidad::BIGINT ELSE -m.cantidad::BIGINT END AS cantidad,
   NULL::BIGINT AS anterior,NULL::BIGINT AS resultado,'Documento original'::text AS motivo
  FROM movimiento_inventario m WHERE m.fecha>=now()-interval '400 days'
  ORDER BY m.fecha DESC,m.id_movimiento DESC LIMIT 26)
 UNION ALL
 (SELECT 'A'::text AS origen,a.id_ajuste AS id,a.fecha,a.id_producto,a.id_usuario,a.tipo_evento::text AS tipo,
   a.cantidad AS cantidad,NULL::BIGINT AS anterior,NULL::BIGINT AS resultado,a.motivo::text AS motivo
  FROM ajuste_inventario a WHERE a.fecha>=now()-interval '400 days'
  ORDER BY a.fecha DESC,a.id_ajuste DESC LIMIT 26)
 UNION ALL
 (SELECT 'R'::text AS origen,r.id AS id,r.fecha,r.id_producto,r.id_usuario,'AJUSTE'::text AS tipo,
   r.cantidad AS cantidad,r.anterior AS anterior,r.resultado AS resultado,r.motivo::text AS motivo
  FROM ajuste_manual r WHERE r.fecha>=now()-interval '400 days'
  ORDER BY r.fecha DESC,r.id DESC LIMIT 26))
SELECT m.*,p.nombre,c.nombre AS categoria,u.nombre_usuario AS responsable
FROM (SELECT * FROM h ORDER BY fecha DESC,origen DESC,id DESC LIMIT 26 OFFSET 0) m
JOIN producto p USING(id_producto) JOIN categoria c USING(id_categoria) JOIN usuario u USING(id_usuario)
ORDER BY m.fecha DESC,m.origen DESC,m.id DESC;

-- 4) Control de consistencia: debe devolver 0 filas.
SELECT s.id_producto FROM v_stock s
WHERE s.stock_actual <> (SELECT COALESCE(sum(m.cantidad),0) FROM v_movimientos m WHERE m.id_producto=s.id_producto)
LIMIT 5;
