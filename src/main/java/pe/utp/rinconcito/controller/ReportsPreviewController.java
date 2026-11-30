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
  private final pe.utp.rinconcito.dao.ProductDao products;

  public ReportsPreviewController(
      ReportService reports, pe.utp.rinconcito.dao.ProductDao products) {
    this.reports = reports;
    this.products = products;
  }

  @GetMapping("/reports")
  public String preview(
      @RequestParam(defaultValue = "inventory") String type,
      @RequestParam(required = false) LocalDate from,
      @RequestParam(required = false) LocalDate to,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "0") long category,
      Model model,
      HttpSession session) {
    q = pe.utp.rinconcito.dao.jdbc.SearchDao.text(q);
    category = Math.max(0, category);
    var report = reports.read(type, from, to, q, category);
    model.addAttribute("categories", products.categories());
    model.addAttribute("q", q);
    model.addAttribute("category", category);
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
