package pe.utp.rinconcito.dao.jdbc;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ReportDao {
  private final JdbcTemplate jdbc;

  public ReportDao(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public List<Map<String, Object>> sales(LocalDate from, LocalDate to) {
    return jdbc.queryForList(
        "SELECT id_venta,fecha_pago,tipo_pago,total FROM v_venta_total WHERE fecha_pago>=? AND"
            + " fecha_pago<? ORDER BY fecha_pago,id_venta",
        Timestamp.valueOf(from.atStartOfDay()),
        Timestamp.valueOf(to.plusDays(1).atStartOfDay()));
  }

  public List<Map<String, Object>> slow() {
    return jdbc.queryForList(
        """
        SELECT p.id_producto,p.nombre,s.stock_actual,
          CURRENT_DATE-COALESCE(MAX(CASE WHEN x.tipo='SALIDA' THEN x.fecha::date END),MIN(CASE WHEN x.tipo='ENTRADA' THEN x.fecha::date END)) AS dias,
          ROUND(s.stock_actual*p.precio,2) AS valor_estimado
        FROM producto p JOIN v_stock s USING(id_producto) JOIN movimiento_inventario x USING(id_producto)
        WHERE p.estado=true AND s.stock_actual>0 GROUP BY p.id_producto,p.nombre,s.stock_actual,p.precio
        HAVING CURRENT_DATE-COALESCE(MAX(CASE WHEN x.tipo='SALIDA' THEN x.fecha::date END),MIN(CASE WHEN x.tipo='ENTRADA' THEN x.fecha::date END))>30
        ORDER BY dias DESC,p.nombre
        """);
  }

  public List<Map<String, Object>> orders(LocalDate from, LocalDate to) {
    return jdbc.queryForList(
        "SELECT p.codigo,p.fecha,v.nombre AS proveedor,pr.nombre AS"
            + " producto,d.cantidad,d.precio,d.cantidad*d.precio AS subtotal,p.estado FROM pedido p"
            + " JOIN detalle_pedido d USING(id_pedido) JOIN proveedor v USING(id_proveedor) JOIN"
            + " producto pr USING(id_producto) WHERE p.fecha>=? AND p.fecha<? ORDER BY"
            + " p.fecha,p.id_pedido,d.id_producto",
        Timestamp.valueOf(from.atStartOfDay()),
        Timestamp.valueOf(to.plusDays(1).atStartOfDay()));
  }

  public List<Map<String, Object>> receipts(LocalDate from, LocalDate to) {
    return jdbc.queryForList(
        "SELECT i.guia,i.fecha,p.codigo AS pedido,v.nombre AS proveedor,pr.nombre AS"
            + " producto,d.cantidad,d.costo,d.cantidad*d.costo AS subtotal,i.estado FROM"
            + " ingreso_mercaderia i LEFT JOIN pedido p USING(id_pedido) JOIN proveedor v ON"
            + " v.id_proveedor=i.id_proveedor LEFT JOIN detalle_ingreso d USING(id_ingreso) LEFT"
            + " JOIN producto pr USING(id_producto) WHERE i.fecha>=? AND i.fecha<? ORDER BY"
            + " i.fecha,i.id_ingreso,d.id_detalle_ingreso",
        Timestamp.valueOf(from.atStartOfDay()),
        Timestamp.valueOf(to.plusDays(1).atStartOfDay()));
  }

  public void slowDecision(long id, String decision, String login) {
    jdbc.update(
        "INSERT INTO accion_baja_rotacion(id_producto,decision,id_usuario) SELECT ?,?,id_usuario"
            + " FROM usuario WHERE nombre_usuario=? AND estado=true",
        id,
        decision,
        login);
  }
}
