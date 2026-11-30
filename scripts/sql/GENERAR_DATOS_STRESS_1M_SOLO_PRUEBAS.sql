-- Adaptación del generador anterior. SOLO prueba aislada, esquema temporal stress_*.
-- El ejecutor JUnit fija rinconcito.stress.volume en la misma conexión.
-- No ejecuta MIGRACION_ESCALA_1M ni modifica v_stock/triggers.
DO $$ BEGIN
 IF current_database() NOT LIKE 'rinconcito_test_%' OR current_schema() NOT LIKE 'stress_%' THEN
   RAISE EXCEPTION 'Solo base rinconcito_test_* y esquema stress_*';
 END IF;
 IF current_setting('rinconcito.stress.volume')::int NOT IN (1000,10000,100000,1000000) THEN
   RAISE EXCEPTION 'Volumen de prueba no permitido';
 END IF;
END $$;
INSERT INTO producto(nombre,precio,id_categoria,descripcion)
SELECT (ARRAY['Leche','Arroz','Agua','Fideos'])[1+(n%4)]||' STRESS-'||lpad(n::text,7,'0'),
       4.50,1,'DATOS SINTETICOS'
FROM generate_series((SELECT count(*)::int+1 FROM producto),
                     current_setting('rinconcito.stress.volume')::int) n;
INSERT INTO inventario(id_producto,stock_minimo)
SELECT id_producto,2 FROM producto ON CONFLICT(id_producto) DO NOTHING;
ANALYZE producto;
ANALYZE inventario;
