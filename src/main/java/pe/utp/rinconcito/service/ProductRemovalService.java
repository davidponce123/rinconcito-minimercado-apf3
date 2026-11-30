package pe.utp.rinconcito.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.utp.rinconcito.dao.InventoryDao;
import pe.utp.rinconcito.dao.ProductDao;
import pe.utp.rinconcito.dao.jdbc.AdminDao;

/** Eliminación administrativa: la presencia de historial obliga a conservar el producto. */
@Service
public class ProductRemovalService {
  private final ProductDao products;
  private final InventoryDao inventory;
  private final AccessService access;
  private final AdminDao audit;

  public ProductRemovalService(
      ProductDao products, InventoryDao inventory, AccessService access, AdminDao audit) {
    this.products = products;
    this.inventory = inventory;
    this.access = access;
    this.audit = audit;
  }

  /**
   * @return true si se desactivó por historial; false si se eliminó sin referencias.
   */
  @Transactional
  public boolean remove(long id, String login) {
    long actor = access.admin(login).id();
    if (id <= 0) throw new IllegalArgumentException("Producto inválido");
    // Mismo orden de bloqueo que ventas/recepciones. El bloqueo del producto protege las FK.
    inventory.lockProduct(id);
    String name = products.lockForRemoval(id);
    boolean history = products.hasHistory(id);
    if (history) products.deactivate(id);
    else products.removeUnused(id);
    audit.audit(
        "producto",
        id,
        "CAMBIO_ESTADO",
        actor,
        (history
                ? "Eliminación solicitada: desactivado para conservar historial. "
                : "Eliminación definitiva de producto sin referencias. ")
            + "Nombre: "
            + name);
    return history;
  }
}
