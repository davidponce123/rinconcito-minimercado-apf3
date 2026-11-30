package pe.utp.rinconcito.controller;

import java.security.Principal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import pe.utp.rinconcito.dao.jdbc.ReportDao;

@Controller
public class SlowMovingController {
  private final ReportDao reports;

  public SlowMovingController(ReportDao reports) {
    this.reports = reports;
  }

  @GetMapping("/slow-moving")
  public String list(Model model) {
    model.addAttribute("items", reports.slow());
    return "slow-moving";
  }

  @PostMapping("/slow-moving/{id}/decision")
  public String decision(@PathVariable long id, @RequestParam String decision, Principal actor) {
    if (decision == null || decision.isBlank() || decision.length() > 40)
      throw new IllegalArgumentException("Decisión inválida");
    reports.slowDecision(id, decision, actor.getName());
    return "redirect:/slow-moving";
  }
}
