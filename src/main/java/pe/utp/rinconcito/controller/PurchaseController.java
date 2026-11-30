package pe.utp.rinconcito.controller;

import java.math.BigDecimal;
import java.security.Principal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import pe.utp.rinconcito.dao.ProductDao;
import pe.utp.rinconcito.dao.jdbc.AdminDao;
import pe.utp.rinconcito.dao.jdbc.PurchaseDao;
import pe.utp.rinconcito.domain.*;
import pe.utp.rinconcito.service.PurchaseService;

@Controller
public class PurchaseController {
  private final PurchaseDao dao;
  private final PurchaseService service;
  private final ProductDao products;
  private final AdminDao admin;

  public PurchaseController(
      PurchaseDao dao, PurchaseService service, ProductDao products, AdminDao admin) {
    this.dao = dao;
    this.service = service;
    this.products = products;
    this.admin = admin;
  }

  @GetMapping("/orders")
  public String list(Model model) {
    model.addAttribute("items", dao.list());
    return "orders";
  }

  @GetMapping("/orders/new")
  public String form(Model model) {
    model.addAttribute("products", products.all().stream().filter(Product::active).toList());
    model.addAttribute(
        "suppliers",
        admin.suppliers("").stream().filter(s -> Boolean.TRUE.equals(s.get("estado"))).toList());
    model.addAttribute("requestId", UUID.randomUUID());
    return "order-form";
  }

  @PostMapping("/orders")
  public String create(
      @RequestParam long supplierId,
      @RequestParam List<Long> productId,
      @RequestParam List<Integer> quantity,
      @RequestParam List<BigDecimal> price,
      @RequestParam(defaultValue = "") String note,
      @RequestParam UUID requestId,
      Principal actor,
      RedirectAttributes flash) {
    if (productId.size() != quantity.size() || productId.size() != price.size())
      throw new IllegalArgumentException("Líneas incompletas");
    List<OrderLine> lines = new ArrayList<>();
    for (int i = 0; i < productId.size(); i++)
      lines.add(new OrderLine(productId.get(i), quantity.get(i), price.get(i)));
    long id = service.create(supplierId, lines, note, requestId, actor.getName());
    flash.addFlashAttribute("success", "Pedido registrado; el stock no cambia");
    return "redirect:/orders/" + id;
  }

  @GetMapping("/orders/{id}")
  public String detail(@PathVariable long id, Model model) {
    var lines = dao.lines(id);
    model.addAttribute("order", dao.order(id));
    model.addAttribute("items", lines);
    model.addAttribute("receipts", dao.receipts(id));
    model.addAttribute(
        "total",
        lines.stream()
            .map(r -> (BigDecimal) r.get("subtotal"))
            .reduce(BigDecimal.ZERO, BigDecimal::add));
    model.addAttribute("requestId", UUID.randomUUID());
    return "order-detail";
  }

  @PostMapping("/orders/{id}/receive")
  public String receive(
      @PathVariable long id,
      @RequestParam List<Long> productId,
      @RequestParam List<Integer> quantity,
      @RequestParam(required = false) List<String> expiry,
      @RequestParam(defaultValue = "") String note,
      @RequestParam(defaultValue = "false") boolean close,
      @RequestParam(defaultValue = "false") boolean complementary,
      @RequestParam UUID requestId,
      Principal actor,
      RedirectAttributes flash) {
    if (productId.size() != quantity.size()
        || (expiry != null && !expiry.isEmpty() && expiry.size() != quantity.size()))
      throw new IllegalArgumentException("Líneas incompletas");
    List<ReceiptLine> lines = new ArrayList<>();
    for (int i = 0; i < productId.size(); i++) {
      if (productId.get(i) == null || quantity.get(i) == null)
        throw new IllegalArgumentException("Completa producto y cantidad");
      String date = expiry == null || expiry.isEmpty() ? null : expiry.get(i);
      lines.add(
          new ReceiptLine(
              productId.get(i),
              quantity.get(i),
              BigDecimal.ZERO,
              date == null || date.isBlank() ? null : LocalDate.parse(date)));
    }
    service.receive(id, lines, note, close, complementary, requestId, actor.getName());
    flash.addFlashAttribute("success", "Recepción confirmada e inventario actualizado");
    return "redirect:/orders/" + id;
  }
}
