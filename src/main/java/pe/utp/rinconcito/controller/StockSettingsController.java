package pe.utp.rinconcito.controller;

import java.security.Principal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import pe.utp.rinconcito.dao.ProductDao;
import pe.utp.rinconcito.dao.jdbc.AdminDao;
import pe.utp.rinconcito.service.AdministrationService;

@Controller
public class StockSettingsController {
  private final AdminDao dao;
  private final ProductDao products;
  private final AdministrationService service;

  public StockSettingsController(AdminDao dao, ProductDao products, AdministrationService service) {
    this.dao = dao;
    this.products = products;
    this.service = service;
  }

  @GetMapping("/products/stock")
  public String form(Model model) {
    model.addAttribute("items", dao.stockSettings());
    model.addAttribute("categories", products.categories());
    return "stock-settings";
  }

  @PostMapping("/products/stock")
  public String save(
      @RequestParam long id,
      @RequestParam(required = false) Integer minimum,
      @RequestParam(defaultValue = "false") boolean category,
      Principal actor,
      RedirectAttributes flash) {
    service.stock(id, minimum, category, actor.getName());
    flash.addFlashAttribute("success", "Configuración actualizada");
    return "redirect:/products/stock";
  }
}
