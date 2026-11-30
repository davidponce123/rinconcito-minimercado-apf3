-- Solo lectura, sobre base aislada de pruebas. Refleja el índice de migración4.
EXPLAIN (ANALYZE, BUFFERS)
SELECT id_producto,nombre,precio FROM producto
WHERE estado=true AND nombre ILIKE '%le%' ESCAPE '!'
ORDER BY lower(nombre),id_producto LIMIT 20;
EXPLAIN (ANALYZE, BUFFERS)
SELECT id_producto,nombre,precio FROM producto
WHERE estado=true AND nombre ILIKE '%999999%' ESCAPE '!'
ORDER BY lower(nombre),id_producto LIMIT 20;
EXPLAIN (ANALYZE, BUFFERS)
SELECT stock_actual FROM v_stock WHERE id_producto=1;
