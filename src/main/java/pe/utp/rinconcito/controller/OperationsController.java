package pe.utp.rinconcito.controller;

import java.math.BigDecimal;
import java.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import pe.utp.rinconcito.dao.ProductDao;
import pe.utp.rinconcito.domain.ReceiptLine;
import pe.utp.rinconcito.domain.SaleLine;
import pe.utp.rinconcito.service.SalesService;

/** Controladores MVC; delegan reglas y transacciones a los servicios. */
@Controller
public class OperationsController {
  private final ProductDao products;
  private final pe.utp.rinconcito.dao.jdbc.OperationQueries queries;
  private final pe.utp.rinconcito.service.SaleSubmissionService submissions;
  private final SalesService sales;
  private final pe.utp.rinconcito.dao.jdbc.SearchDao search;
  private final pe.utp.rinconcito.service.ReceiptSubmissionService receiving;

  public OperationsController(
      ProductDao products,
      pe.utp.rinconcito.dao.jdbc.OperationQueries queries,
      SalesService sales,
      pe.utp.rinconcito.dao.jdbc.SearchDao search,
      pe.utp.rinconcito.service.ReceiptSubmissionService receiving,
      pe.utp.rinconcito.service.SaleSubmissionService submissions) {
    this.products = products;
    this.queries = queries;
    this.sales = sales;
    this.search = search;
    this.receiving = receiving;
    this.submissions = submissions;
  }

  @GetMapping("/sales")
  public String sales(
      Model model,
      Principal actor,
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "0") long category,
      @RequestParam(required = false) LocalDate from,
      @RequestParam(required = false) LocalDate to,
      @RequestParam(defaultValue = "0") int page) {
    q = pe.utp.rinconcito.dao.jdbc.SearchDao.text(q);
    category = Math.max(0, category);
    page = Math.max(0, page);
    var result =
        search.sales(
            actor.getName(),
            actor instanceof pe.utp.rinconcito.domain.SessionUser u && u.isAdmin(),
            q,
            category,
            from,
            to,
            page);
    model.addAttribute("items", result.items());
    model.addAttribute("more", result.more());
    model.addAttribute("q", q);
    model.addAttribute("category", category);
    model.addAttribute("categories", products.categories());
    model.addAttribute("from", from);
    model.addAttribute("to", to);
    model.addAttribute("page", page);
    model.addAttribute("requestId", java.util.UUID.randomUUID());
    return "sale-form";
  }

  @GetMapping("/sales/new")
  public String salesForm(Model m, Principal actor) {
    return sales(m, actor, "", 0, null, null, 0);
  }

  @GetMapping("/sales/products")
  @ResponseBody
  public List<java.util.Map<String, Object>> availableProducts(
      @RequestParam(defaultValue = "") String q) {
    return search.available(q);
  }

  @PostMapping("/sales")
  public String sell(
      @RequestParam List<Long> productId,
      @RequestParam List<Integer> quantity,
      @RequestParam String payment,
      @RequestParam java.util.UUID requestId,
      Principal p,
      RedirectAttributes flash) {
    try {
      if (productId.size() != quantity.size())
        throw new IllegalArgumentException("Líneas de venta incompletas");
      List<SaleLine> lines = new ArrayList<>();
      for (int i = 0; i < productId.size(); i++) {
        if (productId.get(i) == null || quantity.get(i) == null)
          throw new IllegalArgumentException("Completa todas las líneas");
        lines.add(new SaleLine(productId.get(i), quantity.get(i)));
      }
      long id = submissions.confirm(lines, payment, p.getName(), requestId);
      flash.addFlashAttribute("success", "Venta #" + id + " confirmada, inventario actualizado");
      return "redirect:/sales";
    } catch (org.springframework.dao.DataIntegrityViolationException e) {
      pe.utp.rinconcito.config.DatabaseDiagnostics.log("Registrar movimiento", e);
      flash.addFlashAttribute("error", "No se pudo registrar la venta. Revisa los datos.");
      return "redirect:/sales/new";
    } catch (IllegalArgumentException | ArithmeticException e) {
      flash.addFlashAttribute("error", e.getMessage());
      return "redirect:/sales/new";
    }
  }

  @GetMapping("/receipts")
  public String receipts(Model m) {
    m.addAttribute("items", queries.receipts());
    return "receipts";
  }

  @GetMapping("/receipts/new")
  public String receiptForm(Model m) {
    m.addAttribute("requestId", java.util.UUID.randomUUID());
    m.addAttribute("products", products.all().stream().filter(p -> p.active()).toList());
    m.addAttribute("suppliers", queries.suppliers());
    return "receipt-form";
  }

  @PostMapping("/receipts")
  public String receive(
      @RequestParam long supplierId,
      @RequestParam java.util.UUID requestId,
      @RequestParam List<Long> productId,
      @RequestParam List<Integer> quantity,
      @RequestParam List<BigDecimal> cost,
      @RequestParam(required = false) List<String> expiry,
      Principal p,
      RedirectAttributes flash) {
    try {
      if (productId.size() != quantity.size() || productId.size() != cost.size())
        throw new IllegalArgumentException("Líneas de recepción incompletas");
      if (expiry != null && !expiry.isEmpty() && expiry.size() != productId.size())
        throw new IllegalArgumentException("Los vencimientos deben corresponder a cada lote");
      List<ReceiptLine> lines = new ArrayList<>();
      for (int i = 0; i < productId.size(); i++) {
        if (productId.get(i) == null || quantity.get(i) == null || cost.get(i) == null)
          throw new IllegalArgumentException("Completa producto, cantidad y costo de cada lote");
        String raw = expiry != null && i < expiry.size() ? expiry.get(i) : "";
        lines.add(
            new ReceiptLine(
                productId.get(i),
                quantity.get(i),
                cost.get(i),
                raw == null || raw.isBlank() ? null : LocalDate.parse(raw)));
      }
      long id = receiving.confirm(supplierId, lines, p.getName(), requestId);
      flash.addFlashAttribute(
          "success", "Recepción #" + id + " registrada, existencias actualizadas");
      return "redirect:/receipts";
    } catch (org.springframework.dao.DuplicateKeyException e) {
      pe.utp.rinconcito.config.DatabaseDiagnostics.log("Registrar movimiento", e);
      flash.addFlashAttribute("error", "La guía ya está registrada para este proveedor");
      return "redirect:/receipts/new";
    } catch (org.springframework.dao.DataIntegrityViolationException e) {
      pe.utp.rinconcito.config.DatabaseDiagnostics.log("Registrar movimiento", e);
      flash.addFlashAttribute(
          "error", "No se pudo registrar la recepción; revisa los datos de los lotes");
      return "redirect:/receipts/new";
    } catch (IllegalArgumentException
        | java.time.format.DateTimeParseException
        | ArithmeticException e) {
      flash.addFlashAttribute("error", e.getMessage());
      return "redirect:/receipts/new";
    }
  }
}
