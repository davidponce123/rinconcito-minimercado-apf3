package pe.utp.rinconcito.dao.jdbc;

import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class InventoryPanelDao {
  private final JdbcTemplate jdbc;

  public InventoryPanelDao(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public record Filter(
      String q,
      long category,
      String status,
      Long stock,
      Long minimum,
      String sort,
      int page,
      LocalDate from,
      LocalDate to,
      String type) {
    public Filter {
      q = SearchDao.text(q);
      page = Math.max(0, page);
      if (page > 40000000) throw new IllegalArgumentException("Página inválida");
      if (from != null && to != null && to.isBefore(from))
        throw new IllegalArgumentException("Fechas inválidas");
    }
  }

  public record Page(List<Map<String, Object>> rows, boolean more) {}

  /**
   * Condición sobre producto (alias p). Sin texto ni categoría no se agrega ningún predicado: así
   * PostgreSQL puede saltar filas con un recorrido solo de índice en las páginas profundas.
   */
  private String condition(Filter f, List<Object> args) {
    List<String> parts = new ArrayList<>();
    if (!f.q().isBlank()) {
      parts.add("(p.nombre ILIKE ? ESCAPE '!' OR p.id_producto::text=?)");
      args.add(SearchDao.pattern(f.q()));
      args.add(f.q());
    }
    if (f.category() != 0) {
      parts.add("p.id_categoria=?");
      args.add(f.category());
    }
    return parts.isEmpty() ? " TRUE " : " " + String.join(" AND ", parts) + " ";
  }

  public Page stock(Filter f) {
    List<Object> a = new ArrayList<>();
    String where = condition(f, a);
    where +=
        switch (f.status()) {
          case "normal" -> " AND s.stock_actual>s.stock_minimo";
          case "bajo" -> " AND s.stock_actual>0 AND s.stock_actual<=s.stock_minimo";
          case "agotado" -> " AND s.stock_actual=0";
          case "activo" -> " AND p.estado=true";
          case "inactivo" -> " AND p.estado=false";
          default -> "";
        };
    if (f.stock() != null) {
      where += " AND s.stock_actual=?";
      a.add(f.stock());
    }
    if (f.minimum() != null) {
      where += " AND s.stock_minimo=?";
      a.add(f.minimum());
    }
    String order =
        switch (f.sort()) {
          case "nombre" -> "p.nombre,p.id_producto";
          case "stock" -> "s.stock_actual,p.id_producto";
          case "desc" -> "p.id_producto DESC";
          default -> "p.id_producto";
        };
    a.add((long) f.page() * 25);
    if (f.stock() == null
        && f.minimum() == null
        && !Set.of("normal", "bajo", "agotado").contains(f.status())
        && !f.sort().equals("stock")) {
      // Primero se eligen solo los 26 ids de la página (recorrido de índice, sin leer saldos de
      // los productos saltados) y después se calculan nombre, categoría y stock de esos 26.
      return bounded(
          jdbc.queryForList(
              "WITH pagina AS MATERIALIZED (SELECT p.id_producto FROM producto p WHERE "
                  + where
                  + " ORDER BY "
                  + order
                  + " LIMIT 26 OFFSET ?) SELECT p.id_producto AS id,p.nombre,p.estado,p.precio,"
                  + "c.nombre AS categoria,s.stock_actual AS stock,s.stock_minimo AS minimo "
                  + "FROM pagina JOIN producto p USING(id_producto) JOIN categoria c USING(id_categoria) "
                  + "JOIN v_stock s USING(id_producto) ORDER BY "
                  + order,
              a.toArray()));
    }
    var rows =
        jdbc.queryForList(
            "SELECT p.id_producto AS id,p.nombre,p.estado,p.precio,c.nombre AS"
                + " categoria,s.stock_actual AS stock,s.stock_minimo AS minimo FROM producto p JOIN"
                + " categoria c USING(id_categoria) JOIN v_stock s USING(id_producto) WHERE "
                + where
                + " ORDER BY "
                + order
                + " LIMIT 26 OFFSET ?",
            a.toArray());
    return bounded(rows);
  }

  /** Indicadores: una sola lectura del saldo agregado (inventario_saldo vía v_stock). */
  public Map<String, Object> metrics() {
    return jdbc.queryForMap(
        "SELECT count(*) AS registrados,count(*) FILTER(WHERE stock_actual>stock_minimo) AS"
            + " normal,count(*) FILTER(WHERE stock_actual>0 AND stock_actual<=stock_minimo) AS"
            + " bajo,count(*) FILTER(WHERE stock_actual=0) AS agotado FROM v_stock");
  }

  /**
   * Historial unificado (movimientos originales, correcciones/anulaciones y ajustes manuales).
   * Cada origen se recorre por su índice de fecha con LIMIT (página*25+26) y solo esas filas
   * candidatas se ordenan y se unen con producto, categoría y usuario.
   */
  public Page history(Filter f) {
    String type = f.type();
    boolean original = type.isBlank() || type.equals("ENTRADA") || type.equals("SALIDA");
    boolean correction = type.isBlank() || type.equals("CORRECCION") || type.equals("ANULACION");
    boolean manual = type.isBlank() || type.equals("AJUSTE");
    if (!original && !correction && !manual) return new Page(List.of(), false);
    List<Object> a = new ArrayList<>();
    boolean filtered = !f.q().isBlank() || f.category() != 0;
    StringBuilder sql = new StringBuilder("WITH ");
    if (filtered)
      sql.append("ids AS MATERIALIZED (SELECT p.id_producto FROM producto p WHERE ")
          .append(condition(f, a))
          .append("), ");
    sql.append("h AS (");
    long candidates = (long) f.page() * 25 + 26;
    boolean first = true;
    if (original) {
      sql.append(
              "(SELECT 'M'::text AS origen,m.id_movimiento AS id,m.fecha,m.id_producto,m.id_usuario,"
                  + "m.tipo::text AS tipo,CASE WHEN m.tipo='ENTRADA' THEN m.cantidad::BIGINT ELSE"
                  + " -m.cantidad::BIGINT END AS cantidad,NULL::BIGINT AS anterior,NULL::BIGINT AS"
                  + " resultado,'Documento original'::text AS motivo FROM movimiento_inventario m"
                  + " WHERE ")
          .append(range("m", f, a, filtered));
      if (!type.isBlank()) {
        sql.append(" AND m.tipo=?");
        a.add(type);
      }
      sql.append(" ORDER BY m.fecha DESC,m.id_movimiento DESC LIMIT ?)");
      a.add(candidates);
      first = false;
    }
    if (correction) {
      if (!first) sql.append(" UNION ALL ");
      sql.append(
              "(SELECT 'A'::text AS origen,a.id_ajuste AS id,a.fecha,a.id_producto,a.id_usuario,"
                  + "a.tipo_evento::text AS tipo,a.cantidad AS cantidad,NULL::BIGINT AS anterior,"
                  + "NULL::BIGINT AS resultado,a.motivo::text AS motivo FROM"
                  + " ajuste_inventario a WHERE ")
          .append(range("a", f, a, filtered));
      if (!type.isBlank()) {
        sql.append(" AND a.tipo_evento=?");
        a.add(type);
      }
      sql.append(" ORDER BY a.fecha DESC,a.id_ajuste DESC LIMIT ?)");
      a.add(candidates);
      first = false;
    }
    if (manual) {
      if (!first) sql.append(" UNION ALL ");
      sql.append(
              "(SELECT 'R'::text AS origen,r.id AS id,r.fecha,r.id_producto,r.id_usuario,"
                  + "'AJUSTE'::text AS tipo,r.cantidad AS cantidad,r.anterior AS anterior,"
                  + "r.resultado AS resultado,r.motivo::text AS motivo FROM ajuste_manual r WHERE ")
          .append(range("r", f, a, filtered))
          .append(" ORDER BY r.fecha DESC,r.id DESC LIMIT ?)");
      a.add(candidates);
    }
    sql.append(
        ") SELECT m.*,p.nombre,c.nombre AS categoria,u.nombre_usuario AS responsable FROM (SELECT"
            + " * FROM h ORDER BY fecha DESC,origen DESC,id DESC LIMIT 26 OFFSET ?) m JOIN producto"
            + " p USING(id_producto) JOIN categoria c USING(id_categoria) JOIN usuario u"
            + " USING(id_usuario) ORDER BY m.fecha DESC,m.origen DESC,m.id DESC");
    a.add((long) f.page() * 25);
    return bounded(jdbc.queryForList(sql.toString(), a.toArray()));
  }

  private String range(String alias, Filter f, List<Object> a, boolean filtered) {
    StringBuilder where = new StringBuilder("TRUE");
    if (f.from() != null) {
      where.append(" AND ").append(alias).append(".fecha>=?");
      a.add(java.sql.Timestamp.valueOf(f.from().atStartOfDay()));
    }
    if (f.to() != null) {
      where.append(" AND ").append(alias).append(".fecha<?");
      a.add(java.sql.Timestamp.valueOf(f.to().plusDays(1).atStartOfDay()));
    }
    if (filtered)
      where.append(" AND ").append(alias).append(".id_producto IN (SELECT id_producto FROM ids)");
    return where.toString();
  }

  private Page bounded(List<Map<String, Object>> rows) {
    return new Page(List.copyOf(rows.subList(0, Math.min(25, rows.size()))), rows.size() > 25);
  }

  public Map<String, Object> product(long id) {
    return jdbc.queryForMap(
        "SELECT p.id_producto AS id,p.nombre,s.stock_actual AS stock FROM producto p JOIN v_stock s"
            + " USING(id_producto) WHERE p.id_producto=?",
        id);
  }

  public Long existing(UUID token) {
    var r = jdbc.queryForList("SELECT id FROM ajuste_manual WHERE request_id=?", Long.class, token);
    return r.isEmpty() ? null : r.getFirst();
  }

  public long save(
      UUID token,
      long product,
      long user,
      long before,
      long delta,
      long after,
      String reason,
      String mode) {
    return jdbc.queryForObject(
        "INSERT INTO"
            + " ajuste_manual(request_id,id_producto,id_usuario,anterior,cantidad,resultado,motivo,modalidad)"
            + " VALUES(?,?,?,?,?,?,?,?) RETURNING id",
        Long.class,
        token,
        product,
        user,
        before,
        delta,
        after,
        reason,
        mode);
  }
}
