-- Migración 6: rendimiento de Inventario con millones de productos/movimientos.
-- Aditiva y reversible: no modifica documentos, movimientos ni ajustes existentes.
-- inventario_saldo guarda el saldo agregado por producto, mantenido por triggers en la misma
-- transacción que cada movimiento/ajuste; v_stock conserva su contrato (mismas columnas).
CREATE TABLE IF NOT EXISTS inventario_saldo (
 id_producto INTEGER PRIMARY KEY REFERENCES producto(id_producto) ON DELETE CASCADE,
 stock BIGINT NOT NULL DEFAULT 0
) @@

INSERT INTO inventario_saldo(id_producto,stock)
SELECT t.id_producto,SUM(t.delta)::BIGINT FROM (
 SELECT id_producto,CASE WHEN tipo='ENTRADA' THEN cantidad::BIGINT ELSE -cantidad::BIGINT END AS delta FROM movimiento_inventario
 UNION ALL SELECT id_producto,cantidad FROM ajuste_inventario
 UNION ALL SELECT id_producto,cantidad FROM ajuste_manual) t
GROUP BY t.id_producto
ON CONFLICT (id_producto) DO UPDATE SET stock=EXCLUDED.stock @@

-- Todo producto con inventario tiene fila de saldo (0 si aún no tiene movimientos).
INSERT INTO inventario_saldo(id_producto,stock)
SELECT id_producto,0 FROM inventario ON CONFLICT (id_producto) DO NOTHING @@

CREATE OR REPLACE FUNCTION fn_inventario_saldo_inicial() RETURNS trigger
LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
BEGIN
 INSERT INTO inventario_saldo(id_producto,stock) VALUES (NEW.id_producto,0) ON CONFLICT (id_producto) DO NOTHING;
 RETURN NEW;
END $$ @@

DROP TRIGGER IF EXISTS tg_saldo_inicial ON inventario @@
CREATE TRIGGER tg_saldo_inicial AFTER INSERT ON inventario
 FOR EACH ROW EXECUTE FUNCTION fn_inventario_saldo_inicial() @@

CREATE OR REPLACE FUNCTION fn_saldo_movimiento() RETURNS trigger
LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
BEGIN
 IF TG_OP IN ('DELETE','UPDATE') THEN
  INSERT INTO inventario_saldo(id_producto,stock) VALUES (OLD.id_producto,-(CASE WHEN OLD.tipo='ENTRADA' THEN OLD.cantidad::BIGINT ELSE -OLD.cantidad::BIGINT END))
  ON CONFLICT (id_producto) DO UPDATE SET stock=inventario_saldo.stock+EXCLUDED.stock;
 END IF;
 IF TG_OP IN ('INSERT','UPDATE') THEN
  INSERT INTO inventario_saldo(id_producto,stock) VALUES (NEW.id_producto,CASE WHEN NEW.tipo='ENTRADA' THEN NEW.cantidad::BIGINT ELSE -NEW.cantidad::BIGINT END)
  ON CONFLICT (id_producto) DO UPDATE SET stock=inventario_saldo.stock+EXCLUDED.stock;
  RETURN NEW;
 END IF;
 RETURN OLD;
END $$ @@

CREATE OR REPLACE FUNCTION fn_saldo_ajuste() RETURNS trigger
LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
BEGIN
 IF TG_OP IN ('DELETE','UPDATE') THEN
  INSERT INTO inventario_saldo(id_producto,stock) VALUES (OLD.id_producto,-(OLD.cantidad::BIGINT))
  ON CONFLICT (id_producto) DO UPDATE SET stock=inventario_saldo.stock+EXCLUDED.stock;
 END IF;
 IF TG_OP IN ('INSERT','UPDATE') THEN
  INSERT INTO inventario_saldo(id_producto,stock) VALUES (NEW.id_producto,NEW.cantidad::BIGINT)
  ON CONFLICT (id_producto) DO UPDATE SET stock=inventario_saldo.stock+EXCLUDED.stock;
  RETURN NEW;
 END IF;
 RETURN OLD;
END $$ @@

DROP TRIGGER IF EXISTS tg_saldo_movimiento ON movimiento_inventario @@
CREATE TRIGGER tg_saldo_movimiento AFTER INSERT OR UPDATE OR DELETE ON movimiento_inventario
 FOR EACH ROW EXECUTE FUNCTION fn_saldo_movimiento() @@
DROP TRIGGER IF EXISTS tg_saldo_ajuste ON ajuste_inventario @@
CREATE TRIGGER tg_saldo_ajuste AFTER INSERT OR UPDATE OR DELETE ON ajuste_inventario
 FOR EACH ROW EXECUTE FUNCTION fn_saldo_ajuste() @@
DROP TRIGGER IF EXISTS tg_saldo_manual ON ajuste_manual @@
CREATE TRIGGER tg_saldo_manual AFTER INSERT OR UPDATE OR DELETE ON ajuste_manual
 FOR EACH ROW EXECUTE FUNCTION fn_saldo_ajuste() @@

-- Mismo contrato de columnas; el saldo sale del agregado en lugar de recorrer movimientos.
CREATE OR REPLACE VIEW v_stock AS
SELECT p.id_producto,p.nombre,COALESCE(i.stock_minimo,c.stock_minimo,2) AS stock_minimo,
 s.stock::BIGINT AS stock_actual
FROM producto p JOIN inventario i USING(id_producto) JOIN categoria c USING(id_categoria)
JOIN inventario_saldo s USING(id_producto) @@

-- Historial paginado: cada origen se recorre ordenado por fecha con LIMIT propio.
CREATE INDEX IF NOT EXISTS idx_manual_fecha_id ON ajuste_manual(fecha,id) @@
CREATE INDEX IF NOT EXISTS idx_ajuste_producto_fecha_id ON ajuste_inventario(id_producto,fecha,id_ajuste) @@
CREATE INDEX IF NOT EXISTS idx_mov_producto_fecha_id ON movimiento_inventario(id_producto,fecha,id_movimiento) @@
-- Orden por stock y filtros por estado de existencias.
CREATE INDEX IF NOT EXISTS idx_saldo_stock ON inventario_saldo(stock,id_producto) @@
