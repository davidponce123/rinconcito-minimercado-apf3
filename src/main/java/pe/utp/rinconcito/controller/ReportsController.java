package pe.utp.rinconcito.controller;

import jakarta.servlet.http.*;
import java.io.IOException;
import java.time.LocalDate;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import pe.utp.rinconcito.service.ReportService;

@Controller
public class ReportsController {
  private final ReportService reports;

  public ReportsController(ReportService reports) {
    this.reports = reports;
  }

  @GetMapping("/reports/{type}.xlsx")
  public void excel(
      @PathVariable String type,
      @RequestParam(required = false) LocalDate from,
      @RequestParam(required = false) LocalDate to,
      @RequestParam(required = false) String snapshot,
      HttpSession session,
      HttpServletResponse response)
      throws IOException {
    if (type.equals("slow-moving")) type = "slow";
    ReportService.Report report;
    if (snapshot != null) {
      if (!snapshot.equals(session.getAttribute("reportToken"))
          || !(session.getAttribute("reportSnapshot") instanceof ReportService.Report saved)
          || !saved.type().equals(type))
        throw new IllegalArgumentException("Vista previa vencida; vuelve a generar el reporte");
      report = (ReportService.Report) session.getAttribute("reportSnapshot");
    } else report = reports.read(type, from, to);
    try (Workbook book = new XSSFWorkbook()) {
      Sheet sheet = book.createSheet(report.sheet());
      CellStyle header = book.createCellStyle();
      Font bold = book.createFont();
      bold.setBold(true);
      header.setFont(bold);
      CellStyle money = book.createCellStyle();
      money.setDataFormat(book.createDataFormat().getFormat("#,##0.00"));
      CellStyle date = book.createCellStyle();
      date.setDataFormat(book.createDataFormat().getFormat("dd/mm/yyyy hh:mm"));
      Row titles = sheet.createRow(0);
      for (int i = 0; i < report.headers().size(); i++) {
        Cell c = titles.createCell(i);
        c.setCellValue(report.headers().get(i));
        c.setCellStyle(header);
      }
      int n = 1;
      for (var record : report.rows()) {
        Row row = sheet.createRow(n++);
        for (int i = 0; i < report.keys().size(); i++) {
          String key = report.keys().get(i);
          Object value = record.get(key);
          Cell cell = row.createCell(i);
          if (value instanceof java.util.Date d) {
            cell.setCellValue(d);
            cell.setCellStyle(date);
          } else if (value instanceof Number number) {
            cell.setCellValue(number.doubleValue());
            if (key.equals(report.moneyKey()) || key.equals("precio") || key.equals("costo"))
              cell.setCellStyle(money);
          } else cell.setCellValue(value == null ? "" : value.toString());
        }
      }
      if (!report.moneyKey().isEmpty()) {
        Row total = sheet.createRow(n);
        int col = report.keys().indexOf(report.moneyKey());
        total
            .createCell(Math.max(0, col - 1))
            .setCellValue("TOTAL (" + report.rows().size() + " registros)");
        Cell c = total.createCell(col);
        c.setCellValue(report.total().doubleValue());
        c.setCellStyle(money);
      }
      sheet.createFreezePane(0, 1);
      for (int i = 0; i < report.keys().size(); i++) {
        sheet.autoSizeColumn(i);
        sheet.setColumnWidth(i, Math.min(sheet.getColumnWidth(i) + 512, 15000));
      }
      // Construir antes de comenzar la respuesta evita enviar un XLSX parcial si falla la
      // generación.
      var bytes = new java.io.ByteArrayOutputStream();
      book.write(bytes);
      response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
      response.setHeader(
          "Content-Disposition", "attachment; filename=rinconcito_" + type + ".xlsx");
      response.getOutputStream().write(bytes.toByteArray());
    } catch (IOException e) {
      org.slf4j.LoggerFactory.getLogger(getClass()).error("Falló exportación del reporte {}", type);
      throw e;
    }
  }
}
