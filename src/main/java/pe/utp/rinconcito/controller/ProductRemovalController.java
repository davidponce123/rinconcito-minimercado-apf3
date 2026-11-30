package pe.utp.rinconcito.controller;

import java.security.Principal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import pe.utp.rinconcito.service.ProductRemovalService;

@Controller
public class ProductRemovalController {
  private final ProductRemovalService service;

  public ProductRemovalController(ProductRemovalService service) {
    this.service = service;
  }

  @PostMapping("/products/{id}/delete")
  public String remove(@PathVariable long id, Principal actor, RedirectAttributes flash) {
    boolean retained = service.remove(id, actor.getName());
    flash.addFlashAttribute(
        "success",
        retained
            ? "Producto desactivado: tiene historial asociado y se ha conservado íntegramente."
            : "Producto eliminado: no tenía operaciones asociadas.");
    return "redirect:/products";
  }
}
