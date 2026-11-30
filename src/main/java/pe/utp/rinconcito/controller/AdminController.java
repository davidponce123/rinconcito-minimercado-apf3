package pe.utp.rinconcito.controller;

import java.security.Principal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import pe.utp.rinconcito.dao.jdbc.AdminDao;
import pe.utp.rinconcito.service.AdministrationService;

@Controller
public class AdminController {
  private final AdminDao dao;
  private final AdministrationService service;

  public AdminController(AdminDao dao, AdministrationService service) {
    this.dao = dao;
    this.service = service;
  }

  @GetMapping("/users")
  public String users(Model model) {
    model.addAttribute("items", dao.users());
    return "users";
  }

  @PostMapping("/users")
  public String create(
      @RequestParam String username,
      @RequestParam String fullName,
      @RequestParam String password,
      @RequestParam String role,
      Principal actor,
      RedirectAttributes flash) {
    service.createUser(username, fullName, password, role, actor.getName());
    flash.addFlashAttribute("success", "Usuario creado");
    return "redirect:/users";
  }

  @PostMapping("/users/{id}/update")
  public String update(
      @PathVariable long id,
      @RequestParam String fullName,
      @RequestParam String role,
      @RequestParam boolean active,
      @RequestParam(defaultValue = "") String password,
      Principal actor,
      RedirectAttributes flash) {
    service.updateUser(id, fullName, role, active, password, actor.getName());
    flash.addFlashAttribute("success", "Usuario actualizado");
    return "redirect:/users";
  }

  @PostMapping("/users/{id}/disable")
  public String disable(@PathVariable long id, Principal actor, RedirectAttributes flash) {
    var user = dao.user(id);
    service.updateUser(
        id,
        (String) user.getOrDefault("nombre_completo", user.get("nombre_usuario")),
        (String) user.get("rol"),
        false,
        "",
        actor.getName());
    flash.addFlashAttribute("success", "Usuario deshabilitado");
    return "redirect:/users";
  }

  @GetMapping("/suppliers")
  public String suppliers(@RequestParam(defaultValue = "") String q, Model model) {
    model.addAttribute("items", dao.suppliers(q));
    model.addAttribute("q", q);
    return "suppliers";
  }

  @PostMapping("/suppliers/{id}/toggle")
  public String toggle(
      @PathVariable long id,
      @RequestParam boolean active,
      Principal actor,
      RedirectAttributes flash) {
    service.supplierState(id, active, actor.getName());
    flash.addFlashAttribute("success", "Estado actualizado");
    return "redirect:/suppliers";
  }
}
