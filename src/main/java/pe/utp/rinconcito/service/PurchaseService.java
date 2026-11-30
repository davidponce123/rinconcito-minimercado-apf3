package pe.utp.rinconcito.service;

import java.math.BigDecimal;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.utp.rinconcito.dao.OperationDao;
import pe.utp.rinconcito.dao.ProductDao;
import pe.utp.rinconcito.dao.jdbc.*;
import pe.utp.rinconcito.domain.*;

/** Pedido sin entrada de stock; recepción acumulada y confirmación única en una transacción. */
@Service
public class PurchaseService {
  private final PurchaseDao dao;
  private final OperationDao operations;
  private final ProductDao products;
  private final ReceivingService receiving;
  private final AccessService access;
  private final AdminDao audit;

  public PurchaseService(
      PurchaseDao dao,
      OperationDao operations,
      ProductDao products,
      ReceivingService receiving,
      AccessService access,
      AdminDao audit) {
    this.dao = dao;
    this.operations = operations;
    this.products = products;
    this.receiving = receiving;
    this.access = access;
    this.audit = audit;
  }

  public static BigDecimal total(List<OrderLine> lines) {
    if (lines == null || lines.isEmpty())
      throw new IllegalArgumentException("Agrega al menos un producto");
    Set<Long> seen = new HashSet<>();
    BigDecimal total = BigDecimal.ZERO;
    for (var line : lines) {
      if (line == null
          || line.productId() <= 0
          || line.quantity() <= 0
          || !seen.add(line.productId())
          || line.price() == null
          || line.price().signum() < 0
          || line.price().stripTrailingZeros().scale() > 2
          || line.price().compareTo(new BigDecimal("99999999.99")) > 0)
        throw new IllegalArgumentException("Productos, cantidades y precios inválidos o repetidos");
      total = total.add(line.subtotal());
    }
    return total;
  }

  @Transactional
  public long create(long supplier, List<OrderLine> lines, String note, UUID token, String login) {
    long actor = access.admin(login).id();
    total(lines);
    checkNote(note);
    dao.lockRequest(token);
    Long existing = dao.existingOrder(token);
    if (existing != null) return existing;
    if (!operations.supplierActive(supplier))
      throw new IllegalArgumentException("Proveedor no disponible");
    for (var line : lines) products.activeById(line.productId());
    long id = dao.create(supplier, actor, note, token);
    for (var line : lines) dao.line(id, line);
    audit.audit("pedido", id, "INSERT", actor, "Pedido registrado; total=" + total(lines));
    return id;
  }

  @Transactional
  public long receive(
      long id,
      List<ReceiptLine> lines,
      String note,
      boolean close,
      boolean complementary,
      UUID token,
      String login) {
    long actor = access.admin(login).id();
    checkNote(note);
    dao.lockRequest(token);
    Long existing = dao.existingReceipt(token);
    if (existing != null) return existing;
    var order = dao.lock(id);
    if ("COMPLETO".equals(order.get("estado")))
      throw new IllegalArgumentException("El pedido ya está completo");
    if (Boolean.TRUE.equals(order.get("cerrado")) && !complementary)
      throw new IllegalArgumentException("Autoriza la recepción complementaria del pedido cerrado");
    var requested = dao.lines(id);
    Map<Long, Long> remaining = new HashMap<>();
    Map<Long, BigDecimal> prices = new HashMap<>();
    for (var row : requested) {
      long product = ((Number) row.get("id_producto")).longValue();
      remaining.put(
          product,
          ((Number) row.get("cantidad")).longValue() - ((Number) row.get("recibido")).longValue());
      prices.put(product, (BigDecimal) row.get("precio"));
    }
    List<ReceiptLine> actual = new ArrayList<>();
    Map<Long, Long> totals = new HashMap<>();
    if (lines == null) throw new IllegalArgumentException("Líneas incompletas");
    for (var line : lines) {
      if (line == null || line.quantity() < 0 || !remaining.containsKey(line.productId()))
        throw new IllegalArgumentException("Producto o cantidad inválidos");
      totals.merge(line.productId(), (long) line.quantity(), Math::addExact);
      if (totals.get(line.productId()) > remaining.get(line.productId()))
        throw new IllegalArgumentException("La cantidad recibida supera lo pendiente");
      if (line.quantity() > 0)
        actual.add(
            new ReceiptLine(
                line.productId(),
                line.quantity(),
                prices.get(line.productId()),
                line.expiration()));
    }
    long receipt;
    if (actual.isEmpty())
      receipt =
          operations.createReceipt(
              ((Number) order.get("id_proveedor")).longValue(), dao.guide(), actor);
    else
      receipt =
          receiving.register(
              ((Number) order.get("id_proveedor")).longValue(), dao.guide(), actual, login);
    dao.link(receipt, id, note, token);
    dao.refresh(id, close);
    audit.audit("ingreso_mercaderia", receipt, "INSERT", actor, "Recepción del pedido " + id);
    return receipt;
  }

  private void checkNote(String note) {
    if (note != null && note.length() > 500)
      throw new IllegalArgumentException("Observación: máximo 500 caracteres");
  }
}
