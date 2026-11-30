-- Solo índices: no sustituir v_stock ni los movimientos/ajustes de la versión actual.
CREATE INDEX IF NOT EXISTS idx_producto_busqueda_activo
    ON producto (lower(nombre),id_producto) WHERE estado=true;
