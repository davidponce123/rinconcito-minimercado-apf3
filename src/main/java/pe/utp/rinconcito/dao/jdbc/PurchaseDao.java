package pe.utp.rinconcito.dao.jdbc;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import pe.utp.rinconcito.domain.OrderLine;

@Repository
public class PurchaseDao {
  private final JdbcTemplate jdbc;

  public PurchaseDao(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public void lockRequest(UUID token) {
    jdbc.queryForList(
        "SELECT pg_advisory_xact_lock(?)",
        token.getMostSignificantBits() ^ token.getLeastSignificantBits());
  }

  public Long existingOrder(UUID token) {
    return jdbc.query(
        "SELECT id_pedido FROM pedido WHERE solicitud=?",
        rs -> rs.next() ? rs.getLong(1) : null,
        token);
  }

  public Long existingReceipt(UUID token) {
    return jdbc.query(
        "SELECT id_ingreso FROM ingreso_mercaderia WHERE solicitud=?",
        rs -> rs.next() ? rs.getLong(1) : null,
        token);
  }

  public Long existingSale(UUID token) {
    return jdbc.query(
        "SELECT id_venta FROM venta WHERE solicitud=?",
        rs -> rs.next() ? rs.getLong(1) : null,
        token);
  }

  public void saleRequest(long id, UUID token) {
    jdbc.update("UPDATE venta SET solicitud=? WHERE id_venta=?", token, id);
  }

  public void receiptRequest(long id, UUID token) {
    jdbc.update("UPDATE ingreso_mercaderia SET solicitud=? WHERE id_ingreso=?", token, id);
  }

  public long create(long supplier, long user, String note, UUID token) {
    return jdbc.queryForObject(
        "INSERT INTO pedido(codigo,id_proveedor,id_usuario,observaciones,solicitud) VALUES"
            + " (?,?,?,?,?) RETURNING id_pedido",
        Long.class,
        "PED-" + token,
        supplier,
        user,
        note,
        token);
  }

  public void line(long id, OrderLine line) {
    jdbc.update(
        "INSERT INTO detalle_pedido(id_pedido,id_producto,cantidad,precio) VALUES (?,?,?,?)",
        id,
        line.productId(),
        line.quantity(),
        line.price());
  }

  public Map<String, Object> lock(long id) {
    return jdbc.queryForMap("SELECT * FROM pedido WHERE id_pedido=? FOR UPDATE", id);
  }

  public Map<String, Object> order(long id) {
    return jdbc.queryForMap(
        "SELECT p.*,v.nombre AS proveedor,u.nombre_usuario AS responsable FROM pedido p JOIN"
            + " proveedor v USING(id_proveedor) JOIN usuario u USING(id_usuario) WHERE id_pedido=?",
        id);
  }

  public List<Map<String, Object>> list() {
    return jdbc.queryForList(
        "SELECT p.*,v.nombre AS proveedor,(SELECT SUM(cantidad*precio) FROM detalle_pedido WHERE"
            + " id_pedido=p.id_pedido) AS total FROM pedido p JOIN proveedor v USING(id_proveedor)"
            + " ORDER BY fecha DESC");
  }

  public List<Map<String, Object>> lines(long id) {
    return jdbc.queryForList(
        """
        SELECT d.id_producto,p.nombre,d.cantidad,d.precio,d.cantidad*d.precio AS subtotal,
          COALESCE((SELECT SUM(di.cantidad) FROM detalle_ingreso di JOIN ingreso_mercaderia i USING(id_ingreso)
            WHERE i.id_pedido=d.id_pedido AND i.estado='INGRESADO' AND di.id_producto=d.id_producto),0) AS recibido
        FROM detalle_pedido d JOIN producto p USING(id_producto) WHERE d.id_pedido=? ORDER BY d.id_producto
        """,
        id);
  }

  public String guide() {
    return jdbc.queryForObject(
        "SELECT 'RIN-' || lpad(nextval('guia_interna_seq')::text,12,'0')", String.class);
  }

  public void link(long receipt, long order, String note, UUID token) {
    jdbc.update(
        "UPDATE ingreso_mercaderia SET id_pedido=?,observaciones=?,solicitud=? WHERE id_ingreso=?",
        order,
        note,
        token,
        receipt);
  }

  public void refresh(long id, boolean close) {
    var lines = lines(id);
    boolean complete =
        lines.stream()
            .allMatch(
                r ->
                    ((Number) r.get("recibido")).longValue()
                        == ((Number) r.get("cantidad")).longValue());
    jdbc.update(
        "UPDATE pedido SET estado=?,cerrado=(cerrado OR ? OR ?) WHERE id_pedido=?",
        complete ? "COMPLETO" : close ? "INCOMPLETO" : "ABIERTO",
        close,
        complete,
        id);
    jdbc.update(
        "UPDATE pedido SET estado='INCOMPLETO' WHERE id_pedido=? AND cerrado=true AND"
            + " estado='ABIERTO'",
        id);
  }

  public List<Map<String, Object>> receipts(long id) {
    return jdbc.queryForList(
        "SELECT * FROM ingreso_mercaderia WHERE id_pedido=? ORDER BY fecha", id);
  }
}
