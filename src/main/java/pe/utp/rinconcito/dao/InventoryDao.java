package pe.utp.rinconcito.dao;

import java.util.List;
import pe.utp.rinconcito.domain.Stock;

/** Operaciones de inventario. El bloqueo evita sobreventa concurrente. */
public interface InventoryDao {
  void inheritMinimum(long productId);

  void lockProduct(long productId);

  long available(long productId);

  List<Stock> stock();

  void setup(long productId, long minStock);

  void incoming(long productId, int quantity, long receiptId, long userId);

  void outgoing(long productId, int quantity, long saleId, long userId);
}
