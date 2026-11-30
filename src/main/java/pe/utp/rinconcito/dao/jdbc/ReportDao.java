package pe.utp.rinconcito.dao.jdbc;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ReportDao {
  public static final int MAX_ROWS = 10000;
  private final JdbcTemplate jdbc;

  public ReportDao(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public List<Map<String, Object>> sales(LocalDate from, LocalDate to) {
    return filtered("sales", from, to, "", 0);
  }

  public List<Map<String, Object>> orders(LocalDate from, LocalDate to) {
    return filtered("orders", from, to, "", 0);
  }

  public List<Map<String, Object>> receipts(LocalDate from, LocalDate to) {
    return filtered("receipts", from, to, "", 0);
  }

  public List<Map<String, Object>> slow() {
    return filtered("slow", null, null, "", 0);
  }

  /** Límite explícito: nunca exportar un resultado truncado como si estuviera completo. */
  public List<Map<String, Object>> filtered(
      String type, LocalDate from, LocalDate to, String q, long category) {
    String condition = " COALESCE(pr.nombre,'') ILIKE ? ESCAPE '!' AND (?=0 OR pr.id_categoria=?) ";
    String sql;
    List<Object> args = new ArrayList<>();
    if (Set.of("sales", "orders", "receipts").contains(type)) {
      args.add(Timestamp.valueOf(from.atStartOfDay()));
      args.add(Timestamp.valueOf(to.plusDays(1).atStartOfDay()));
    }
    args.add(SearchDao.pattern(q));
    args.add(category);
    args.add(category);
    sql =
        switch (type) {
          case "sales" ->
              """
              SELECT v.id_venta,v.fecha_pago,v.tipo_pago,v.total FROM v_venta_total v
              WHERE v.fecha_pago>=? AND v.fecha_pago<? AND EXISTS (
              SELECT 1 FROM detalle_venta d JOIN producto pr USING(id_producto)
              WHERE d.id_venta=v.id_venta AND
              """
                  + condition
                  + ") ORDER BY v.fecha_pago,v.id_venta";
          case "orders" ->
              """
              SELECT p.codigo,p.fecha,v.nombre AS proveedor,pr.nombre AS producto,
              d.cantidad,d.precio,d.cantidad*d.precio AS subtotal,p.estado FROM pedido p
              JOIN detalle_pedido d USING(id_pedido) JOIN proveedor v USING(id_proveedor)
              JOIN producto pr USING(id_producto) WHERE p.fecha>=? AND p.fecha<? AND
              """
                  + condition
                  + " ORDER BY p.fecha,p.id_pedido,d.id_producto";
          case "receipts" ->
              """
              SELECT i.id_ingreso,i.guia,i.fecha,p.codigo AS pedido,v.nombre AS proveedor,pr.nombre AS producto,
              d.cantidad,d.costo,d.cantidad*d.costo AS subtotal,i.estado FROM ingreso_mercaderia i
              LEFT JOIN pedido p USING(id_pedido) JOIN proveedor v ON v.id_proveedor=i.id_proveedor
              LEFT JOIN detalle_ingreso d USING(id_ingreso) LEFT JOIN producto pr USING(id_producto)
              WHERE i.fecha>=? AND i.fecha<? AND
              """
                  + condition
                  + " ORDER BY i.fecha,i.id_ingreso,d.id_detalle_ingreso";
          case "inventory" ->
              """
              SELECT pr.id_producto AS id,pr.nombre,s.stock_actual AS stock,s.stock_minimo AS minimo,
              CASE WHEN s.stock_actual<=s.stock_minimo THEN 'SÍ' ELSE 'NO' END AS reponer
              FROM producto pr JOIN v_stock s USING(id_producto) WHERE
              """
                  + condition
                  + " ORDER BY pr.nombre,pr.id_producto";
          case "slow" ->
              """
              SELECT pr.id_producto,pr.nombre,s.stock_actual,
              CURRENT_DATE-COALESCE(MAX(CASE WHEN x.tipo='SALIDA' THEN x.fecha::date END),MIN(CASE WHEN x.tipo='ENTRADA' THEN x.fecha::date END)) AS dias,
              ROUND(s.stock_actual*pr.precio,2) AS valor_estimado FROM producto pr
              JOIN v_stock s USING(id_producto) JOIN movimiento_inventario x USING(id_producto)
              WHERE pr.estado=true AND s.stock_actual>0 AND
              """
                  + condition
                  + """
                  GROUP BY pr.id_producto,pr.nombre,s.stock_actual,pr.precio
                  HAVING CURRENT_DATE-COALESCE(MAX(CASE WHEN x.tipo='SALIDA' THEN x.fecha::date END),MIN(CASE WHEN x.tipo='ENTRADA' THEN x.fecha::date END))>30
                  ORDER BY dias DESC,pr.nombre,pr.id_producto
                  """;
          default -> throw new IllegalArgumentException("Reporte desconocido");
        };
    var rows = jdbc.queryForList(sql + " LIMIT " + (MAX_ROWS + 1), args.toArray());
    if (rows.size() > MAX_ROWS)
      throw new IllegalArgumentException(
          "El reporte supera 10000 registros. Reduce el rango de fechas o filtra por nombre y"
              + " categoría.");
    return rows;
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
