package pe.utp.rinconcito.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.utp.rinconcito.dao.InventoryDao;
import pe.utp.rinconcito.dao.jdbc.ReportDao;

@Service
public class ReportService {
  public record Report(
      String type,
      String sheet,
      List<String> headers,
      List<String> keys,
      List<Map<String, Object>> rows,
      BigDecimal total,
      String moneyKey,
      LocalDate from,
      LocalDate to)
      implements java.io.Serializable {}

  private final ReportDao dao;
  private final InventoryDao inventory;

  public ReportService(ReportDao dao, InventoryDao inventory) {
    this.dao = dao;
    this.inventory = inventory;
  }

  @Transactional(readOnly = true)
  public Report read(String type, LocalDate from, LocalDate to) {
    if (!Set.of("inventory", "sales", "slow", "orders", "receipts").contains(type))
      throw new IllegalArgumentException("Reporte desconocido");
    LocalDate begin = from == null ? LocalDate.now().minusDays(30) : from,
        end = to == null ? LocalDate.now() : to;
    if (end.isBefore(begin) || end.isAfter(begin.plusYears(2)))
      throw new IllegalArgumentException("Rango de fechas no válido (máximo dos años)");
    List<Map<String, Object>> rows;
    List<String> headers, keys;
    String sheet, money = "";
    switch (type) {
      case "inventory" -> {
        sheet = "Stock";
        headers = List.of("ID", "Producto", "Existencias", "Stock mínimo", "Reponer");
        keys = List.of("id", "nombre", "stock", "minimo", "reponer");
        rows =
            inventory.stock().stream()
                .map(
                    s ->
                        Map.<String, Object>of(
                            "id",
                            s.productId(),
                            "nombre",
                            s.name(),
                            "stock",
                            s.quantity(),
                            "minimo",
                            s.minimum(),
                            "reponer",
                            s.needsReorder() ? "SÍ" : "NO"))
                .toList();
      }
      case "sales" -> {
        sheet = "Ventas pagadas";
        headers = List.of("Venta", "Fecha de pago", "Forma de pago", "Total S/");
        keys = List.of("id_venta", "fecha_pago", "tipo_pago", "total");
        rows = dao.sales(begin, end);
        money = "total";
      }
      case "slow" -> {
        sheet = "Baja rotación";
        headers = List.of("ID", "Producto", "Stock", "Días sin salida", "Valor estimado S/");
        keys = List.of("id_producto", "nombre", "stock_actual", "dias", "valor_estimado");
        rows = dao.slow();
        money = "valor_estimado";
      }
      case "orders" -> {
        sheet = "Pedidos";
        headers =
            List.of(
                "Código",
                "Fecha",
                "Proveedor",
                "Producto",
                "Cantidad",
                "Precio S/",
                "Subtotal S/",
                "Estado");
        keys =
            List.of(
                "codigo",
                "fecha",
                "proveedor",
                "producto",
                "cantidad",
                "precio",
                "subtotal",
                "estado");
        rows = dao.orders(begin, end);
        money = "subtotal";
      }
      default -> {
        sheet = "Recepciones";
        headers =
            List.of(
                "Guía interna",
                "Fecha",
                "Pedido",
                "Proveedor",
                "Producto",
                "Cantidad",
                "Costo S/",
                "Subtotal S/",
                "Estado");
        keys =
            List.of(
                "guia",
                "fecha",
                "pedido",
                "proveedor",
                "producto",
                "cantidad",
                "costo",
                "subtotal",
                "estado");
        rows = dao.receipts(begin, end);
        money = "subtotal";
      }
    }
    BigDecimal total = BigDecimal.ZERO;
    for (var row : rows)
      if (!money.isEmpty() && row.get(money) != null && !"ANULADO".equals(row.get("estado")))
        total = total.add(new BigDecimal(row.get(money).toString()));
    return new Report(type, sheet, headers, keys, List.copyOf(rows), total, money, begin, end);
  }
}
