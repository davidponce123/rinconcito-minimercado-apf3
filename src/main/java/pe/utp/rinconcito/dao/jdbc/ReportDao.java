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

  public static final Set<String> MOVEMENT_TYPES =
      Set.of("ENTRADA", "SALIDA", "AJUSTE", "CORRECCION", "ANULACION");
  public static final Set<String> ORDER_STATES = Set.of("ABIERTO", "INCOMPLETO", "COMPLETO");
  public static final Set<String> RECEIPT_STATES = Set.of("PENDIENTE", "INGRESADO", "ANULADO");
  public static final Set<String> STOCK_STATES = Set.of("normal", "bajo", "agotado");

  /** Tipo de movimiento: solo aplica al historial de movimientos; vacío = todos. */
  static String movementFilter(String type, String value) {
    String v = value == null ? "" : value.trim();
    if (!type.equals("movements") || v.isEmpty()) return "";
    if (!MOVEMENT_TYPES.contains(v)) throw new IllegalArgumentException("Tipo de movimiento no válido");
    return v;
  }

  /** Estado: pedidos, recepciones y existencias; en los demás reportes no corresponde. */
  static String statusFilter(String type, String value) {
    String v = value == null ? "" : value.trim();
    if (v.isEmpty()) return "";
    Set<String> allowed =
        switch (type) {
          case "orders" -> ORDER_STATES;
          case "receipts" -> RECEIPT_STATES;
          case "inventory" -> STOCK_STATES;
          default -> null;
        };
    if (allowed == null) return "";
    if (!allowed.contains(v)) throw new IllegalArgumentException("Estado no válido");
    return v;
  }

  public List<Map<String, Object>> filtered(
      String type, LocalDate from, LocalDate to, String q, long category) {
    return filtered(type, from, to, q, category, "", "");
  }

  /** Límite explícito: nunca exportar un resultado truncado como si estuviera completo. */
  public List<Map<String, Object>> filtered(
      String type,
      LocalDate from,
      LocalDate to,
      String q,
      long category,
      String movementType,
      String status) {
    var query = query(type, from, to, q, category, movementType, status);
    var rows = jdbc.queryForList(query.sql() + " LIMIT " + (MAX_ROWS + 1), query.args());
    if (rows.size() > MAX_ROWS)
      throw new IllegalArgumentException("El reporte supera 10000 registros");
    return rows;
  }

  public record Query(String sql, Object[] args) {}

  public Query query(String type, LocalDate from, LocalDate to, String q, long category) {
    return query(type, from, to, q, category, "", "");
  }

  public Query query(
      String type,
      LocalDate from,
      LocalDate to,
      String q,
      long category,
      String movementType,
      String status) {
    String movement = movementFilter(type, movementType);
    String state = statusFilter(type, status);
    String extra = "";
    Object extraArg = null;
    switch (type) {
      case "movements" -> {
        if (!movement.isEmpty()) {
          extra = " AND m.tipo=?";
          extraArg = movement;
        }
      }
      case "orders" -> {
        if (!state.isEmpty()) {
          extra = " AND p.estado=?";
          extraArg = state;
        }
      }
      case "receipts" -> {
        if (!state.isEmpty()) {
          extra = " AND i.estado=?";
          extraArg = state;
        }
      }
      case "inventory" ->
          extra =
              switch (state) {
                case "normal" -> " AND s.stock_actual>s.stock_minimo";
                case "bajo" -> " AND s.stock_actual>0 AND s.stock_actual<=s.stock_minimo";
                case "agotado" -> " AND s.stock_actual=0";
                default -> "";
              };
      default -> {}
    }
    String condition =
        " (COALESCE(pr.nombre,'') ILIKE ? ESCAPE '!' OR pr.id_producto::text=?) AND (?=0 OR"
            + " pr.id_categoria=?) ";
    String sql;
    List<Object> args = new ArrayList<>();
    if (Set.of("sales", "orders", "receipts", "inventory-history", "movements").contains(type)) {
      args.add(Timestamp.valueOf(from.atStartOfDay()));
      args.add(Timestamp.valueOf(to.plusDays(1).atStartOfDay()));
    }
    args.add(SearchDao.pattern(q));
    args.add(q);
    args.add(category);
    args.add(category);
    if (extraArg != null) args.add(extraArg);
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
                  + extra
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
                  + extra
                  + " ORDER BY i.fecha,i.id_ingreso,d.id_detalle_ingreso";
          case "inventory-history" ->
              """
              WITH periodo AS (SELECT ?::timestamptz AS inicio,?::timestamptz AS fin),
              saldo AS (SELECT m.id_producto,
                COALESCE(sum(m.cantidad) FILTER(WHERE m.fecha<t.inicio),0) AS inicial,
                COALESCE(sum(m.cantidad) FILTER(WHERE m.fecha>=t.inicio AND m.tipo='ENTRADA'),0) AS entradas,
                COALESCE(-sum(m.cantidad) FILTER(WHERE m.fecha>=t.inicio AND m.tipo='SALIDA'),0) AS salidas,
                COALESCE(sum(m.cantidad) FILTER(WHERE m.fecha>=t.inicio AND m.tipo IN('AJUSTE','CORRECCION')),0) AS ajustes,
                COALESCE(sum(m.cantidad) FILTER(WHERE m.fecha>=t.inicio AND m.tipo='ANULACION'),0) AS anulaciones,
                COALESCE(sum(m.cantidad),0) AS final
                FROM v_movimientos m CROSS JOIN periodo t WHERE m.fecha<t.fin GROUP BY m.id_producto)
              SELECT pr.id_producto AS id,pr.nombre,COALESCE(s.inicial,0) AS inicial,
                COALESCE(s.entradas,0) AS entradas,COALESCE(s.salidas,0) AS salidas,
                COALESCE(s.ajustes,0) AS ajustes,COALESCE(s.anulaciones,0) AS anulaciones,
                COALESCE(s.final,0) AS final FROM producto pr LEFT JOIN saldo s USING(id_producto) WHERE
              """
                  + condition
                  + " ORDER BY pr.id_producto";
          case "movements" ->
              """
              SELECT m.fecha,pr.nombre,m.tipo,m.cantidad,m.anterior,m.resultado,u.nombre_usuario AS responsable,m.motivo
              FROM v_movimientos m JOIN producto pr USING(id_producto) JOIN usuario u USING(id_usuario)
              WHERE m.fecha>=? AND m.fecha<? AND
              """
                  + condition
                  + extra
                  + " ORDER BY m.fecha,m.origen,m.id";
          case "inventory" ->
              """
              SELECT pr.id_producto AS id,pr.nombre,s.stock_actual AS stock,s.stock_minimo AS minimo,
              CASE WHEN s.stock_actual<=s.stock_minimo THEN 'SÍ' ELSE 'NO' END AS reponer
              FROM producto pr JOIN v_stock s USING(id_producto) WHERE
              """
                  + condition
                  + extra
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
    return new Query(sql, args.toArray());
  }

  public List<Map<String, Object>> page(
      String type, LocalDate from, LocalDate to, String q, long category, int page) {
    return page(type, from, to, q, category, "", "", page);
  }

  public List<Map<String, Object>> page(
      String type,
      LocalDate from,
      LocalDate to,
      String q,
      long category,
      String movementType,
      String status,
      int page) {
    var query = query(type, from, to, q, category, movementType, status);
    var args = new ArrayList<>(Arrays.asList(query.args()));
    args.add((long) Math.max(0, page) * 25);
    return jdbc.queryForList(query.sql() + " LIMIT 26 OFFSET ?", args.toArray());
  }

  public long count(String type, LocalDate from, LocalDate to, String q, long category) {
    return count(type, from, to, q, category, "", "");
  }

  public long count(
      String type,
      LocalDate from,
      LocalDate to,
      String q,
      long category,
      String movementType,
      String status) {
    var query = query(type, from, to, q, category, movementType, status);
    return jdbc.queryForObject(
        "SELECT count(*) FROM (" + query.sql() + ") r", Long.class, query.args());
  }

  public java.math.BigDecimal total(
      String type, LocalDate from, LocalDate to, String q, long category, String key) {
    return total(type, from, to, q, category, "", "", key);
  }

  public java.math.BigDecimal total(
      String type,
      LocalDate from,
      LocalDate to,
      String q,
      long category,
      String movementType,
      String status,
      String key) {
    if (key.isEmpty()) return java.math.BigDecimal.ZERO;
    if (!Set.of("total", "subtotal", "valor_estimado").contains(key))
      throw new IllegalArgumentException();
    var query = query(type, from, to, q, category, movementType, status);
    String filter = Set.of("orders", "receipts").contains(type) ? " WHERE estado<>'ANULADO'" : "";
    return jdbc.queryForObject(
        "SELECT COALESCE(sum(" + key + "),0) FROM (" + query.sql() + ") r" + filter,
        java.math.BigDecimal.class,
        query.args());
  }

  public void stream(
      String type,
      LocalDate from,
      LocalDate to,
      String q,
      long category,
      java.util.function.Consumer<Map<String, Object>> sink) {
    stream(type, from, to, q, category, "", "", sink);
  }

  public void stream(
      String type,
      LocalDate from,
      LocalDate to,
      String q,
      long category,
      String movementType,
      java.util.function.Consumer<Map<String, Object>> sink) {
    stream(type, from, to, q, category, movementType, "", sink);
  }

  /** El Excel usa exactamente la misma consulta (y filtros) que la vista previa. */
  public void stream(
      String type,
      LocalDate from,
      LocalDate to,
      String q,
      long category,
      String movementType,
      String status,
      java.util.function.Consumer<Map<String, Object>> sink) {
    final var query = query(type, from, to, q, category, movementType, status);
    var mapper = new org.springframework.jdbc.core.ColumnMapRowMapper();
    jdbc.query(
        c -> {
          var ps = c.prepareStatement(query.sql());
          ps.setFetchSize(500);
          for (int i = 0; i < query.args().length; i++) ps.setObject(i + 1, query.args()[i]);
          return ps;
        },
        (org.springframework.jdbc.core.RowCallbackHandler) rs -> sink.accept(mapper.mapRow(rs, 0)));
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
