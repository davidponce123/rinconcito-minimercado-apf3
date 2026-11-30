package pe.utp.rinconcito.service;

import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.utp.rinconcito.dao.InventoryDao;
import pe.utp.rinconcito.dao.jdbc.*;

@Service
public class InventoryAdjustmentService {
  private final InventoryPanelDao dao;
  private final InventoryDao stock;
  private final AccessService access;
  private final PurchaseDao requests;
  private final AdminDao audit;

  public InventoryAdjustmentService(
      InventoryPanelDao dao,
      InventoryDao stock,
      AccessService access,
      PurchaseDao requests,
      AdminDao audit) {
    this.dao = dao;
    this.stock = stock;
    this.access = access;
    this.requests = requests;
    this.audit = audit;
  }

  @Transactional
  public long adjust(
      long product, long quantity, String mode, String reason, UUID token, String login) {
    long user = access.admin(login).id();
    if (token == null
        || product <= 0
        || quantity < 0
        || reason == null
        || reason.trim().length() < 3
        || reason.length() > 500
        || !Set.of("AUMENTAR", "REDUCIR", "RECUENTO").contains(mode))
      throw new IllegalArgumentException("Datos de ajuste inválidos");
    requests.lockRequest(token);
    Long existing = dao.existing(token);
    if (existing != null) return existing;
    stock.lockProduct(product);
    long before = stock.available(product);
    long delta =
        switch (mode) {
          case "AUMENTAR" -> quantity;
          case "REDUCIR" -> -quantity;
          default -> Math.subtractExact(quantity, before);
        };
    long after = Math.addExact(before, delta);
    if (after < 0) throw new IllegalArgumentException("El ajuste dejaría stock negativo");
    long id = dao.save(token, product, user, before, delta, after, reason.trim(), mode);
    audit.audit(
        "ajuste_manual",
        id,
        "INSERT",
        user,
        reason + "; anterior=" + before + "; variación=" + delta + "; final=" + after);
    return id;
  }
}
