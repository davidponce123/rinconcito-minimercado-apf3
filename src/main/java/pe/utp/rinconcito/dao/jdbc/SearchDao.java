package pe.utp.rinconcito.dao.jdbc;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Consultas acotadas y parametrizadas para búsqueda interactiva. */
@Repository
public class SearchDao {
  private final JdbcTemplate jdbc;

  public SearchDao(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public static String text(String value) {
    String q = value == null ? "" : value.trim();
    if (q.length() > 80)
      throw new IllegalArgumentException("La búsqueda admite hasta 80 caracteres");
    return q;
  }

  public static String pattern(String value) {
    return "%" + text(value).replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
  }

  public List<Map<String, Object>> available(String value) {
    String q = text(value);
    if (q.length() < 2) return List.of();
    return jdbc.queryForList(
        """
        WITH candidatos AS MATERIALIZED (
          SELECT id_producto,nombre,precio,id_categoria FROM producto
          WHERE estado=true AND nombre ILIKE ? ESCAPE '!'
          ORDER BY lower(nombre),id_producto LIMIT 20
        )
        SELECT p.id_producto AS id,p.nombre AS name,p.precio AS price,c.nombre AS category,
          COALESCE((SELECT s.stock_actual FROM v_stock s
                    WHERE s.id_producto=p.id_producto),0) AS stock
        FROM candidatos p JOIN categoria c USING(id_categoria)
        ORDER BY lower(p.nombre),p.id_producto
        """,
        pattern(q));
  }

  public record Page(List<Map<String, Object>> items, boolean more) {}

  public Page sales(
      String login,
      boolean admin,
      String q,
      long category,
      LocalDate from,
      LocalDate to,
      int page) {
    if (from != null && to != null && to.isBefore(from))
      throw new IllegalArgumentException("La fecha final debe ser posterior o igual a la inicial");
    StringBuilder where = new StringBuilder(" WHERE (? OR u.nombre_usuario=?) ");
    List<Object> args = new ArrayList<>(List.of(admin, login));
    if (from != null) {
      where.append(" AND v.fecha_pago>=? ");
      args.add(Timestamp.valueOf(from.atStartOfDay()));
    }
    if (to != null) {
      where.append(" AND v.fecha_pago<? ");
      args.add(Timestamp.valueOf(to.plusDays(1).atStartOfDay()));
    }
    if (!text(q).isEmpty() || category > 0) {
      where.append(
          " AND EXISTS (SELECT 1 FROM detalle_venta d JOIN producto p USING(id_producto) WHERE"
              + " d.id_venta=v.id_venta AND p.nombre ILIKE ? ESCAPE '!' AND (?=0 OR"
              + " p.id_categoria=?)) ");
      args.add(pattern(q));
      args.add(category);
      args.add(category);
    }
    args.add((long) Math.max(0, page) * 25);
    var rows =
        jdbc.queryForList(
            "WITH seleccion AS (SELECT v.* FROM venta v JOIN usuario u USING(id_usuario) "
                + where
                + " ORDER BY v.id_venta DESC LIMIT 26 OFFSET ?) SELECT"
                + " v.id_venta,v.fecha_pago,v.tipo_pago,v.estado, COALESCE((SELECT"
                + " SUM(d.cantidad*d.precio) FROM detalle_venta d WHERE d.id_venta=v.id_venta),0)"
                + " AS total FROM seleccion v ORDER BY v.id_venta DESC",
            args.toArray());
    return new Page(rows.subList(0, Math.min(25, rows.size())), rows.size() > 25);
  }
}
