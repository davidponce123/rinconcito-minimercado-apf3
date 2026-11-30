package pe.utp.rinconcito.dao.jdbc;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class OperationQueries {
  private final JdbcTemplate jdbc;

  public OperationQueries(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public List<Map<String, Object>> sales(String login, boolean admin) {
    return jdbc.queryForList(
        "SELECT v.id_venta,v.fecha_pago,v.tipo_pago,v.estado,COALESCE(SUM(d.cantidad*d.precio),0)"
            + " AS total FROM venta v LEFT JOIN detalle_venta d USING(id_venta) JOIN usuario u"
            + " USING(id_usuario) WHERE (? OR u.nombre_usuario=?) GROUP BY v.id_venta ORDER BY"
            + " v.id_venta DESC LIMIT 100",
        admin,
        login);
  }

  public List<Map<String, Object>> receipts() {
    return jdbc.queryForList(
        "SELECT i.id_ingreso,i.guia,p.nombre AS proveedor,i.fecha,i.estado FROM ingreso_mercaderia"
            + " i JOIN proveedor p USING(id_proveedor) ORDER BY id_ingreso DESC LIMIT 100");
  }

  public List<Map<String, Object>> suppliers() {
    return jdbc.queryForList(
        "SELECT id_proveedor,nombre FROM proveedor WHERE estado=true ORDER BY nombre");
  }
}
