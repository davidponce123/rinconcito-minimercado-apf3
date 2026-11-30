package pe.utp.rinconcito.controller;

import jakarta.servlet.http.HttpSession;
import java.time.LocalDate;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import pe.utp.rinconcito.service.ReportService;

@Controller
public class ReportsPreviewController {
  private final ReportService reports;

  public ReportsPreviewController(ReportService reports) {
    this.reports = reports;
  }

  @GetMapping("/reports")
  public String preview(
      @RequestParam(defaultValue = "inventory") String type,
      @RequestParam(required = false) LocalDate from,
      @RequestParam(required = false) LocalDate to,
      @RequestParam(defaultValue = "0") int page,
      Model model,
      HttpSession session) {
    var report = reports.read(type, from, to);
    String token = java.util.UUID.randomUUID().toString();
    session.setAttribute("reportSnapshot", report);
    session.setAttribute("reportToken", token);
    int current = Math.max(0, Math.min(page, Math.max(0, (report.rows().size() - 1) / 25)));
    model.addAttribute("report", report);
    model.addAttribute(
        "items",
        report.rows().subList(current * 25, Math.min(report.rows().size(), current * 25 + 25)));
    model.addAttribute("page", current);
    model.addAttribute("pages", Math.max(1, (report.rows().size() + 24) / 25));
    model.addAttribute("snapshot", token);
    return "reports-preview";
  }
}
