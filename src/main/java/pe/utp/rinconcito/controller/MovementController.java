package pe.utp.rinconcito.controller;

import java.security.Principal;
import java.util.*;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import pe.utp.rinconcito.dao.jdbc.MovementDao;
import pe.utp.rinconcito.domain.SaleLine;
import pe.utp.rinconcito.service.MovementService;

@Controller
public class MovementController {
  private final MovementDao dao;
  private final MovementService service;

  public MovementController(MovementDao dao, MovementService service) {
    this.dao = dao;
    this.service = service;
  }

  @GetMapping("/sales/{id}/edit")
  public String sale(@PathVariable long id, Model m) {
    m.addAttribute("document", dao.sale(id, false));
    m.addAttribute("items", dao.saleLines(id));
    m.addAttribute("history", dao.history("venta", id));
    m.addAttribute("sale", true);
    m.addAttribute("id", id);
    return "movement-edit";
  }

  @GetMapping("/receipts/{id}/edit")
  public String receipt(@PathVariable long id, Model m) {
    m.addAttribute("document", dao.receipt(id, false));
    m.addAttribute("items", dao.receiptLines(id));
    m.addAttribute("history", dao.history("ingreso_mercaderia", id));
    m.addAttribute("sale", false);
    m.addAttribute("id", id);
    return "movement-edit";
  }

  @PostMapping("/sales/{id}/update")
  public String saleSave(
      @PathVariable long id,
      @RequestParam List<Long> productId,
      @RequestParam List<Integer> quantity,
      @RequestParam String reason,
      @RequestParam(defaultValue = "false") boolean cancel,
      Principal actor,
      RedirectAttributes flash) {
    if (productId.size() != quantity.size())
      throw new IllegalArgumentException("Líneas incompletas");
    List<SaleLine> lines = new ArrayList<>();
    for (int i = 0; i < quantity.size(); i++)
      lines.add(new SaleLine(productId.get(i), quantity.get(i)));
    service.sale(id, lines, cancel, reason, actor.getName());
    flash.addFlashAttribute("success", "Movimiento actualizado; inventario conciliado");
    return "redirect:/sales/" + id + "/edit";
  }

  @PostMapping("/receipts/{id}/update")
  public String receiptSave(
      @PathVariable long id,
      @RequestParam(required = false) List<Long> detailId,
      @RequestParam(required = false) List<Integer> quantity,
      @RequestParam String reason,
      @RequestParam(defaultValue = "false") boolean cancel,
      Principal actor,
      RedirectAttributes flash) {
    service.receipt(id, detailId, quantity, cancel, reason, actor.getName());
    flash.addFlashAttribute("success", "Recepción actualizada; inventario conciliado");
    return "redirect:/receipts/" + id + "/edit";
  }
}
