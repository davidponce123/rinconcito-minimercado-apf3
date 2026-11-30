package pe.utp.rinconcito.dao.jdbc;

import java.math.BigDecimal;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class MovementDao {
  private final JdbcTemplate jdbc;

  public MovementDao(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public Map<String, Object> sale(long id, boolean lock) {
    return jdbc.queryForMap(
        "SELECT * FROM venta WHERE id_venta=?" + (lock ? " FOR UPDATE" : ""), id);
  }

  public Map<String, Object> receipt(long id, boolean lock) {
    return jdbc.queryForMap(
        "SELECT * FROM ingreso_mercaderia WHERE id_ingreso=?" + (lock ? " FOR UPDATE" : ""), id);
  }

  public List<Map<String, Object>> saleLines(long id) {
    return jdbc.queryForList(
        "SELECT d.*,p.nombre FROM detalle_venta d JOIN producto p USING(id_producto) WHERE"
            + " id_venta=? ORDER BY id_producto",
        id);
  }

  public List<Map<String, Object>> receiptLines(long id) {
    return jdbc.queryForList(
        "SELECT d.*,p.nombre FROM detalle_ingreso d JOIN producto p USING(id_producto) WHERE"
            + " id_ingreso=? ORDER BY id_detalle_ingreso",
        id);
  }

  public void saleLine(long id, long product, int quantity, BigDecimal price) {
    jdbc.update(
        "INSERT INTO detalle_venta(id_venta,id_producto,cantidad,precio) VALUES (?,?,?,?) ON"
            + " CONFLICT(id_venta,id_producto) DO UPDATE SET cantidad=EXCLUDED.cantidad",
        id,
        product,
        quantity,
        price);
  }

  public void receiptLine(long detail, int quantity) {
    jdbc.update(
        "UPDATE detalle_ingreso SET cantidad=? WHERE id_detalle_ingreso=?", quantity, detail);
  }

  public void cancelSale(long id) {
    jdbc.update("UPDATE venta SET estado='ANULADA' WHERE id_venta=?", id);
  }

  public void cancelReceipt(long id) {
    jdbc.update("UPDATE ingreso_mercaderia SET estado='ANULADO' WHERE id_ingreso=?", id);
  }

  public void adjust(long product, long delta, long actor, Long sale, Long receipt, String reason) {
    adjust(product, delta, actor, sale, receipt, reason, false);
  }

  public void adjust(
      long product,
      long delta,
      long actor,
      Long sale,
      Long receipt,
      String reason,
      boolean cancel) {
    if (delta != 0)
      jdbc.update(
          "INSERT INTO"
              + " ajuste_inventario(id_producto,cantidad,id_usuario,id_venta,id_ingreso,motivo,tipo_evento)"
              + " VALUES (?,?,?,?,?,?,?)",
          product,
          delta,
          actor,
          sale,
          receipt,
          reason,
          cancel ? "ANULACION" : "CORRECCION");
  }

  public List<Map<String, Object>> history(String table, long id) {
    return jdbc.queryForList(
        "SELECT a.fecha,a.accion,a.detalle,u.nombre_usuario FROM auditoria_cambio a JOIN usuario u"
            + " USING(id_usuario) WHERE tabla_afectada=? AND id_registro=? ORDER BY fecha DESC",
        table,
        id);
  }
}
