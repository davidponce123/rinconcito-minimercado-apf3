package pe.utp.rinconcito.service;

import java.math.BigDecimal;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.utp.rinconcito.dao.InventoryDao;
import pe.utp.rinconcito.dao.ProductDao;
import pe.utp.rinconcito.dao.jdbc.*;
import pe.utp.rinconcito.domain.SaleLine;

/** Correcciones administrativas con diferencias de stock y auditoría del documento anterior. */
@Service
public class MovementService {
  private final MovementDao dao;
  private final InventoryDao inventory;
  private final ProductDao products;
  private final PurchaseDao orders;
  private final AdminDao audit;
  private final AccessService access;

  public MovementService(
      MovementDao dao,
      InventoryDao inventory,
      ProductDao products,
      PurchaseDao orders,
      AdminDao audit,
      AccessService access) {
    this.dao = dao;
    this.inventory = inventory;
    this.products = products;
    this.orders = orders;
    this.audit = audit;
    this.access = access;
  }

  @Transactional
  public void sale(long id, List<SaleLine> lines, boolean cancel, String reason, String login) {
    long actor = access.admin(login).id();
    reason(reason);
    var sale = dao.sale(id, true);
    if ("ANULADA".equals(sale.get("estado"))) {
      if (cancel) return;
      throw new IllegalArgumentException("La venta ya está anulada");
    }
    var before = dao.saleLines(id);
    Map<Long, Integer> next = new TreeMap<>();
    Map<Long, Integer> previous = new TreeMap<>();
    Map<Long, BigDecimal> prices = new HashMap<>();
    for (var row : before) {
      long p = ((Number) row.get("id_producto")).longValue();
      previous.put(p, ((Number) row.get("cantidad")).intValue());
      prices.put(p, (BigDecimal) row.get("precio"));
    }
    if (!cancel) {
      if (lines == null || lines.isEmpty())
        throw new IllegalArgumentException("La venta necesita productos");
      for (var line : lines) {
        if (line == null
            || line.quantity() < 0
            || line.productId() <= 0
            || next.putIfAbsent(line.productId(), line.quantity()) != null)
          throw new IllegalArgumentException("Líneas inválidas o duplicadas");
      }
      if (next.values().stream().noneMatch(q -> q > 0))
        throw new IllegalArgumentException("Usa anular para retirar todos los productos");
    }
    var ids = new TreeSet<>(previous.keySet());
    ids.addAll(next.keySet());
    for (long p : ids) inventory.lockProduct(p);
    for (long p : ids) {
      long delta = (long) previous.getOrDefault(p, 0) - next.getOrDefault(p, 0);
      if (inventory.available(p) + delta < 0)
        throw new IllegalArgumentException("Stock insuficiente para guardar la edición");
      if (!prices.containsKey(p)) prices.put(p, products.activeById(p).price());
    }
    for (long p : ids) {
      long delta = (long) previous.getOrDefault(p, 0) - next.getOrDefault(p, 0);
      dao.adjust(p, delta, actor, id, null, reason, cancel);
      if (!cancel) dao.saleLine(id, p, next.getOrDefault(p, 0), prices.get(p));
    }
    if (cancel) dao.cancelSale(id);
    audit.audit(
        "venta",
        id,
        cancel ? "CAMBIO_ESTADO" : "UPDATE",
        actor,
        reason + "; antes=" + before + "; después=" + next);
  }

  @Transactional
  public void receipt(
      long id,
      List<Long> details,
      List<Integer> quantities,
      boolean cancel,
      String reason,
      String login) {
    long actor = access.admin(login).id();
    reason(reason);
    var initial = dao.receipt(id, false);
    Long order =
        initial.get("id_pedido") == null ? null : ((Number) initial.get("id_pedido")).longValue();
    if (order != null) orders.lock(order);
    var receipt = dao.receipt(id, true);
    if ("ANULADO".equals(receipt.get("estado"))) {
      if (cancel) return;
      throw new IllegalArgumentException("La recepción ya está anulada");
    }
    var before = dao.receiptLines(id);
    Map<Long, Integer> requested = new HashMap<>();
    if (!cancel) {
      if (details == null
          || quantities == null
          || details.size() != quantities.size()
          || details.size() != before.size())
        throw new IllegalArgumentException("Incluye todos los lotes");
      for (int i = 0; i < details.size(); i++) {
        if (quantities.get(i) == null
            || quantities.get(i) < 0
            || requested.putIfAbsent(details.get(i), quantities.get(i)) != null)
          throw new IllegalArgumentException("Lotes inválidos");
      }
    }
    Map<Long, Long> delta = new TreeMap<>();
    for (var row : before) {
      long detail = ((Number) row.get("id_detalle_ingreso")).longValue();
      if (!cancel && !requested.containsKey(detail))
        throw new IllegalArgumentException("Lote ajeno a la recepción");
      long p = ((Number) row.get("id_producto")).longValue();
      delta.merge(
          p,
          (long) (cancel ? 0 : requested.get(detail)) - ((Number) row.get("cantidad")).longValue(),
          Long::sum);
    }
    if (order != null)
      for (var row : orders.lines(order)) {
        long p = ((Number) row.get("id_producto")).longValue();
        long received = ((Number) row.get("recibido")).longValue() + delta.getOrDefault(p, 0L);
        if (received > ((Number) row.get("cantidad")).longValue() || received < 0)
          throw new IllegalArgumentException("La edición supera las cantidades del pedido");
      }
    for (long p : delta.keySet()) inventory.lockProduct(p);
    for (var entry : delta.entrySet())
      if (inventory.available(entry.getKey()) + entry.getValue() < 0)
        throw new IllegalArgumentException(
            "No se puede retirar mercadería ya vendida: stock insuficiente");
    for (var entry : delta.entrySet())
      dao.adjust(entry.getKey(), entry.getValue(), actor, null, id, reason, cancel);
    if (cancel) dao.cancelReceipt(id);
    else for (var entry : requested.entrySet()) dao.receiptLine(entry.getKey(), entry.getValue());
    if (order != null) orders.refresh(order, false);
    audit.audit(
        "ingreso_mercaderia",
        id,
        cancel ? "CAMBIO_ESTADO" : "UPDATE",
        actor,
        reason + "; antes=" + before + "; después=" + requested);
  }

  private void reason(String reason) {
    if (reason == null || reason.isBlank() || reason.length() > 500)
      throw new IllegalArgumentException("Indica el motivo (máximo 500 caracteres)");
  }
}
