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
    return read(type, from, to, "", 0);
  }

  @Transactional(readOnly = true)
  public Report read(String type, LocalDate from, LocalDate to, String q, long category) {
    return build(type, from, to, q, category, "", "", -2);
  }

  @Transactional(
      readOnly = true,
      isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  public Report page(String type, LocalDate from, LocalDate to, String q, long category, int page) {
    return page(type, from, to, q, category, "", "", page);
  }

  /** Vista previa con filtros de tipo de movimiento y estado (se ignoran si no corresponden). */
  @Transactional(
      readOnly = true,
      isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  public Report page(
      String type,
      LocalDate from,
      LocalDate to,
      String q,
      long category,
      String movementType,
      String status,
      int page) {
    return build(type, from, to, q, category, movementType, status, Math.max(0, page));
  }

  public Report metadata(String type, LocalDate from, LocalDate to) {
    return build(type, from, to, "", 0, "", "", -1);
  }

  @Transactional(readOnly = true)
  public long count(String type, LocalDate from, LocalDate to, String q, long category) {
    return dao.count(type, from, to, q, category, "", "");
  }

  @Transactional(readOnly = true)
  public long count(
      String type,
      LocalDate from,
      LocalDate to,
      String q,
      long category,
      String movementType,
      String status) {
    return dao.count(type, from, to, q, category, movementType, status);
  }

  @Transactional(
      readOnly = true,
      isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  public void stream(
      String type,
      LocalDate from,
      LocalDate to,
      String q,
      long category,
      java.util.function.Consumer<Map<String, Object>> sink) {
    dao.stream(type, from, to, q, category, "", "", sink);
  }

  /** Mismo conjunto de filtros que la vista previa: lo que se ve es lo que se exporta. */
  @Transactional(
      readOnly = true,
      isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  public void stream(
      String type,
      LocalDate from,
      LocalDate to,
      String q,
      long category,
      String movementType,
      String status,
      java.util.function.Consumer<Map<String, Object>> sink) {
    dao.stream(type, from, to, q, category, movementType, status, sink);
  }

  private Report build(
      String type,
      LocalDate from,
      LocalDate to,
      String q,
      long category,
      String movementType,
      String status,
      int page) {
    if (!Set.of(
            "inventory", "inventory-history", "movements", "sales", "slow", "orders", "receipts")
        .contains(type)) throw new IllegalArgumentException("Reporte desconocido");
    LocalDate begin = from == null ? LocalDate.now().minusDays(30) : from,
        end = to == null ? LocalDate.now() : to;
    if (end.isBefore(begin) || end.isAfter(begin.plusYears(2)))
      throw new IllegalArgumentException("Rango de fechas no válido (máximo dos años)");
    List<Map<String, Object>> rows;
    List<String> headers, keys;
    String sheet, money = "";
    switch (type) {
      case "inventory-history" -> {
        sheet = "Inventario histórico";
        headers =
            List.of(
                "ID",
                "Producto",
                "Stock inicial",
                "Entradas",
                "Salidas",
                "Ajustes",
                "Anulaciones",
                "Stock final");
        keys =
            List.of(
                "id",
                "nombre",
                "inicial",
                "entradas",
                "salidas",
                "ajustes",
                "anulaciones",
                "final");
        rows =
            page == -1
                ? List.of()
                : (page == -2
                    ? dao.filtered(type, begin, end, q, category, movementType, status)
                    : dao.page(type, begin, end, q, category, movementType, status, page));
      }
      case "movements" -> {
        sheet = "Movimientos";
        headers =
            List.of(
                "Fecha",
                "Producto",
                "Tipo",
                "Variación",
                "Anterior",
                "Resultado",
                "Responsable",
                "Motivo");
        keys =
            List.of(
                "fecha",
                "nombre",
                "tipo",
                "cantidad",
                "anterior",
                "resultado",
                "responsable",
                "motivo");
        rows =
            page == -1
                ? List.of()
                : (page == -2
                    ? dao.filtered(type, begin, end, q, category, movementType, status)
                    : dao.page(type, begin, end, q, category, movementType, status, page));
      }
      case "inventory" -> {
        sheet = "Stock";
        headers = List.of("ID", "Producto", "Existencias", "Stock mínimo", "Reponer");
        keys = List.of("id", "nombre", "stock", "minimo", "reponer");
        rows =
            page == -1
                ? List.of()
                : (page == -2
                    ? dao.filtered(type, begin, end, q, category, movementType, status)
                    : dao.page(type, begin, end, q, category, movementType, status, page));
      }
      case "sales" -> {
        sheet = "Ventas pagadas";
        headers = List.of("Venta", "Fecha de pago", "Forma de pago", "Total S/");
        keys = List.of("id_venta", "fecha_pago", "tipo_pago", "total");
        rows =
            page == -1
                ? List.of()
                : (page == -2
                    ? dao.filtered(type, begin, end, q, category, movementType, status)
                    : dao.page(type, begin, end, q, category, movementType, status, page));
        money = "total";
      }
      case "slow" -> {
        sheet = "Baja rotación";
        headers = List.of("ID", "Producto", "Stock", "Días sin salida", "Valor estimado S/");
        keys = List.of("id_producto", "nombre", "stock_actual", "dias", "valor_estimado");
        rows =
            page == -1
                ? List.of()
                : (page == -2
                    ? dao.filtered(type, begin, end, q, category, movementType, status)
                    : dao.page(type, begin, end, q, category, movementType, status, page));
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
        rows =
            page == -1
                ? List.of()
                : (page == -2
                    ? dao.filtered(type, begin, end, q, category, movementType, status)
                    : dao.page(type, begin, end, q, category, movementType, status, page));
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
        rows =
            page == -1
                ? List.of()
                : (page == -2
                    ? dao.filtered(type, begin, end, q, category, movementType, status)
                    : dao.page(type, begin, end, q, category, movementType, status, page));
        money = "subtotal";
      }
    }
    BigDecimal total = BigDecimal.ZERO;
    for (var row : rows)
      if (!money.isEmpty() && row.get(money) != null && !"ANULADO".equals(row.get("estado")))
        total = total.add(new BigDecimal(row.get(money).toString()));
    if (page >= 0) total = dao.total(type, begin, end, q, category, movementType, status, money);
    return new Report(type, sheet, headers, keys, List.copyOf(rows), total, money, begin, end);
  }
}
