package pe.utp.rinconcito.controller;

import java.math.BigDecimal;
import java.security.Principal;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.util.UriComponentsBuilder;
import pe.utp.rinconcito.dao.ProductDao;
import pe.utp.rinconcito.dao.jdbc.InventoryPanelDao;
import pe.utp.rinconcito.service.*;

@Controller
public class InventoryController {
  private final ReportService reports;
  private final InventoryPanelDao dao;
  private final ProductDao products;
  private final InventoryAdjustmentService adjustments;
  private final AdministrationService admin;
  private final CatalogService catalog;
  private final ProductRemovalService removal;

  public InventoryController(
      InventoryPanelDao dao,
      ProductDao products,
      InventoryAdjustmentService adjustments,
      AdministrationService admin,
      ReportService reports,
      CatalogService catalog,
      ProductRemovalService removal) {
    this.catalog = catalog;
    this.removal = removal;
    this.reports = reports;
    this.dao = dao;
    this.products = products;
    this.adjustments = adjustments;
    this.admin = admin;
  }

  @GetMapping("/inventory/history.xlsx")
  public void export(
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "0") long category,
      @RequestParam(required = false) LocalDate from,
      @RequestParam(required = false) LocalDate to,
      @RequestParam(defaultValue = "") String type,
      jakarta.servlet.http.HttpServletResponse response)
      throws java.io.IOException {
    pe.utp.rinconcito.service.StreamingReportExcel.write(
        reports, "movements", from, to, q, category, type, response);
  }

  @GetMapping("/inventory")
  public String list(
      @RequestParam(defaultValue = "stock") String tab,
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "0") long category,
      @RequestParam(defaultValue = "") String status,
      @RequestParam(required = false) Long stock,
      @RequestParam(required = false) Long minimum,
      @RequestParam(defaultValue = "id") String sort,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(required = false) LocalDate from,
      @RequestParam(required = false) LocalDate to,
      @RequestParam(defaultValue = "") String type,
      @RequestParam(defaultValue="false") boolean fragment,
      Principal actor,
      Model m) {
    if (!java.util.Set.of("stock", "history", "adjust").contains(tab)) tab = "stock";
    if (!tab.equals("stock")
        && !(actor instanceof pe.utp.rinconcito.domain.SessionUser u && u.isAdmin()))
      throw new org.springframework.web.server.ResponseStatusException(
          org.springframework.http.HttpStatus.FORBIDDEN);
    if(!tab.equals("stock")){if(from==null)from=LocalDate.now().minusDays(30);if(to==null)to=LocalDate.now();}
    var f =
        new InventoryPanelDao.Filter(
            q, category, status, stock, minimum, sort, page, from, to, type);
    m.addAttribute("f", f);
    m.addAttribute("tab", tab);
    m.addAttribute("categories", products.categories());
    var result =
        tab.equals("stock")
            ? dao.stock(f)
            : dao.history(
                new InventoryPanelDao.Filter(
                    q,
                    category,
                    status,
                    stock,
                    minimum,
                    sort,
                    page,
                    from,
                    to,
                    tab.equals("adjust") ? "AJUSTE" : type));
    m.addAttribute("items", result.rows());
    m.addAttribute("more", result.more());
    if(!fragment)m.addAttribute("metrics", dao.metrics());
    var url =
        UriComponentsBuilder.fromPath("/inventory")
            .queryParam("tab", tab)
            .queryParam("q", f.q())
            .queryParam("category", category)
            .queryParam("status", status)
            .queryParam("sort", sort)
            .queryParam("type", type);
    if (stock != null) url.queryParam("stock", stock);
    if (minimum != null) url.queryParam("minimum", minimum);
    if (from != null) url.queryParam("from", from);
    if (to != null) url.queryParam("to", to);
    // Consulta actual (filtros y página) para volver exactamente aquí tras agregar/editar/eliminar.
    m.addAttribute(
        "backQuery",
        url.cloneBuilder().queryParam("page", f.page()).build().encode().getQuery());
    m.addAttribute(
        "previous",
        url.cloneBuilder()
            .queryParam("page", Math.max(0, f.page() - 1))
            .build()
            .encode()
            .toUriString());
    m.addAttribute("next", url.queryParam("page", f.page() + 1).build().encode().toUriString());
    return fragment ? "inventory :: results" : "inventory";
  }

  @GetMapping("/inventory/{id}/adjust")
  public String form(@PathVariable long id, Model m) {
    m.addAttribute("product", dao.product(id));
    m.addAttribute("requestId", UUID.randomUUID());
    return "inventory-adjust";
  }

  @PostMapping("/inventory/{id}/adjust")
  public String adjust(
      @PathVariable long id,
      @RequestParam long quantity,
      @RequestParam String mode,
      @RequestParam String reason,
      @RequestParam UUID requestId,
      Principal actor,
      RedirectAttributes f) {
    adjustments.adjust(id, quantity, mode, reason, requestId, actor.getName());
    f.addFlashAttribute("success", "Ajuste registrado y existencias actualizadas");
    return "redirect:/inventory?tab=adjust&q=" + id;
  }

  @PostMapping("/inventory/{id}/minimum")
  public String minimum(
      @PathVariable long id,
      @RequestParam(required = false) Integer minimum,
      @RequestParam(defaultValue = "") String back,
      Principal actor,
      RedirectAttributes f) {
    admin.stock(id, minimum, false, actor.getName());
    f.addFlashAttribute("success", "Stock mínimo actualizado");
    return back.isBlank() ? "redirect:/inventory?q=" + id : backTo(back);
  }

  /** Solo se acepta una consulta de Inventario ya codificada: nunca una URL arbitraria. */
  static String safeQuery(String back) {
    String query = back == null ? "" : back.trim();
    return query.length() <= 400 && query.matches("[A-Za-z0-9=&%._~+*-]*") ? query : "";
  }

  static String backTo(String back) {
    String query = safeQuery(back);
    return "redirect:/inventory" + (query.isEmpty() ? "" : "?" + query);
  }

  @GetMapping("/inventory/products/new")
  public String newProduct(@RequestParam(defaultValue = "") String back, Model m) {
    m.addAttribute("categories", products.categories());
    m.addAttribute("back", safeQuery(back));
    return "inventory-product-form";
  }

  @PostMapping("/inventory/products")
  public String createProduct(
      @RequestParam String name,
      @RequestParam BigDecimal price,
      @RequestParam long categoryId,
      @RequestParam(required = false) Long minimum,
      @RequestParam(defaultValue = "") String back,
      RedirectAttributes f) {
    try {
      long id = catalog.createProductWithMinimum(name, price, categoryId, minimum);
      f.addFlashAttribute(
          "success", "Producto registrado #" + id + ". Ya aparece en Inventario con stock 0.");
      return "redirect:/inventory?q=" + id;
    } catch (IllegalArgumentException e) {
      f.addFlashAttribute("error", e.getMessage());
      String query = safeQuery(back);
      return "redirect:/inventory/products/new" + (query.isEmpty() ? "" : "?back=" + query);
    }
  }

  @PostMapping("/inventory/{id}/update")
  public String update(
      @PathVariable long id,
      @RequestParam String name,
      @RequestParam BigDecimal price,
      @RequestParam(defaultValue = "") String back,
      RedirectAttributes f) {
    try {
      catalog.changeProduct(id, name, price);
      f.addFlashAttribute("success", "Producto actualizado");
    } catch (IllegalArgumentException e) {
      f.addFlashAttribute("error", e.getMessage());
    }
    return backTo(back);
  }

  @PostMapping("/inventory/{id}/enable")
  public String enable(
      @PathVariable long id,
      @RequestParam(defaultValue = "") String back,
      RedirectAttributes f) {
    try {
      catalog.reactivate(id);
      f.addFlashAttribute("success", "Producto reactivado");
    } catch (IllegalArgumentException e) {
      f.addFlashAttribute("error", e.getMessage());
    }
    return backTo(back);
  }

  @PostMapping("/inventory/{id}/delete")
  public String delete(
      @PathVariable long id,
      @RequestParam(defaultValue = "") String back,
      Principal actor,
      RedirectAttributes f) {
    boolean retained = removal.remove(id, actor.getName());
    f.addFlashAttribute(
        "success",
        retained
            ? "Producto desactivado: tiene historial asociado y se ha conservado íntegramente."
            : "Producto eliminado: no tenía operaciones asociadas.");
    return backTo(back);
  }
}
