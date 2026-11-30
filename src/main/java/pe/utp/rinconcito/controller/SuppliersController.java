package pe.utp.rinconcito.controller;

import java.security.Principal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import pe.utp.rinconcito.service.AdministrationService;

@Controller
public class SuppliersController {
  private final AdministrationService service;

  public SuppliersController(AdministrationService service) {
    this.service = service;
  }

  @PostMapping({"/suppliers", "/receipts/suppliers"})
  public String create(
      @RequestParam String name,
      @RequestParam String documentType,
      @RequestParam String document,
      Principal actor,
      RedirectAttributes flash) {
    service.supplier(name, documentType, document, actor.getName());
    flash.addFlashAttribute(
        "success", "Proveedor registrado; ya puede seleccionarse en pedidos y recepciones");
    return "redirect:/suppliers";
  }
}
