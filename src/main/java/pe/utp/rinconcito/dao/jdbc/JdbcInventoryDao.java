package pe.utp.rinconcito.dao.jdbc;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import pe.utp.rinconcito.dao.InventoryDao;
import pe.utp.rinconcito.domain.Stock;

@Repository
public class JdbcInventoryDao implements InventoryDao {
  @Override
  public void inheritMinimum(long productId) {
    jdbc.update("UPDATE inventario SET stock_minimo=NULL WHERE id_producto=?", productId);
  }

  private final JdbcTemplate jdbc;

  public JdbcInventoryDao(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public void lockProduct(long productId) {
    Long locked =
        jdbc.query(
            "SELECT id_producto FROM inventario WHERE id_producto=? FOR UPDATE",
            rs -> rs.next() ? rs.getLong(1) : null,
            productId);
    if (locked == null)
      throw new IllegalArgumentException("Producto sin configuración de inventario: " + productId);
  }

  @Override
  public long available(long productId) {
    Long result =
        jdbc.queryForObject(
            "SELECT stock_actual FROM v_stock WHERE id_producto=?", Long.class, productId);
    if (result == null) throw new IllegalArgumentException("Stock inexistente");
    return result;
  }

  @Override
  public List<Stock> stock() {
    return jdbc.query(
        "SELECT s.id_producto,s.nombre,s.stock_actual,s.stock_minimo,c.nombre AS categoria FROM"
            + " v_stock s JOIN producto p USING(id_producto) JOIN categoria c USING(id_categoria)"
            + " ORDER BY s.nombre",
        (rs, n) ->
            new Stock(
                rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getLong(4), rs.getString(5)));
  }

  @Override
  public void setup(long productId, long minimum) {
    jdbc.update(
        "INSERT INTO inventario(id_producto,stock_minimo) VALUES (?,?)", productId, minimum);
  }

  @Override
  public void incoming(long productId, int quantity, long receiptId, long userId) {
    jdbc.update(
        "INSERT INTO movimiento_inventario(tipo,cantidad,id_producto,id_usuario,id_ingreso) VALUES"
            + " ('ENTRADA',?,?,?,?)",
        quantity,
        productId,
        userId,
        receiptId);
  }

  @Override
  public void outgoing(long productId, int quantity, long saleId, long userId) {
    jdbc.update(
        "INSERT INTO movimiento_inventario(tipo,cantidad,id_producto,id_usuario,id_venta) VALUES"
            + " ('SALIDA',?,?,?,?)",
        quantity,
        productId,
        userId,
        saleId);
  }
}
