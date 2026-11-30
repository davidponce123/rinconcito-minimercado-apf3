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

  public record Criteria(
      String type,
      LocalDate from,
      LocalDate to,
      String q,
      long category,
      String movement,
      String status)
      implements java.io.Serializable {
    public Criteria(String type, LocalDate from, LocalDate to, String q, long category) {
      this(type, from, to, q, category, "", "");
    }
  }

  @GetMapping("/reports")
  public String preview(
      @RequestParam(defaultValue = "inventory") String type,
      @RequestParam(required = false) LocalDate from,
      @RequestParam(required = false) LocalDate to,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "0") long category,
      @RequestParam(defaultValue = "") String movement,
      @RequestParam(defaultValue = "") String status,
      Model model,
      HttpSession session) {
    q = pe.utp.rinconcito.dao.jdbc.SearchDao.text(q);
    category = Math.max(0, category);
    int current = Math.max(0, page);
    movement = movement.trim();
    status = status.trim();
    var report = reports.page(type, from, to, q, category, movement, status, current);
    model.addAttribute("categories", products.categories());
    model.addAttribute("q", q);
    model.addAttribute("category", category);
    model.addAttribute("movement", movement);
    model.addAttribute("status", status);
    String token = java.util.UUID.randomUUID().toString();
    session.setAttribute(
        "reportSnapshot", new Criteria(type, report.from(), report.to(), q, category, movement, status));
    session.setAttribute("reportToken", token);
    model.addAttribute("report", report);
    model.addAttribute("items", report.rows().subList(0, Math.min(report.rows().size(), 25)));
    model.addAttribute("page", current);
    long count = reports.count(type, report.from(), report.to(), q, category, movement, status);
    model.addAttribute("count", count);
    model.addAttribute("pages", Math.max(1, (count + 24) / 25));
    model.addAttribute("snapshot", token);
    return "reports-preview";
  }
}
