package pe.utp.rinconcito.controller;

import jakarta.servlet.http.*;
import java.io.IOException;
import java.time.LocalDate;
import org.apache.poi.ss.SpreadsheetVersion;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.AreaReference;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFTableStyleInfo;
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
    if (snapshot == null) {
      pe.utp.rinconcito.service.StreamingReportExcel.write(
          reports, type, from, to, "", 0, response);
      return;
    }
    if (session.getAttribute("reportSnapshot")
        instanceof ReportsPreviewController.Criteria criteria) {
      if (!snapshot.equals(session.getAttribute("reportToken")) || !criteria.type().equals(type))
        throw new IllegalArgumentException("Vista previa vencida");
      pe.utp.rinconcito.service.StreamingReportExcel.write(
          reports,
          type,
          criteria.from(),
          criteria.to(),
          criteria.q(),
          criteria.category(),
          criteria.movement(),
          criteria.status(),
          response);
      return;
    }
    ReportService.Report report;
    if (snapshot != null) {
      if (!snapshot.equals(session.getAttribute("reportToken"))
          || !(session.getAttribute("reportSnapshot") instanceof ReportService.Report saved)
          || !saved.type().equals(type))
        throw new IllegalArgumentException("Vista previa vencida; vuelve a generar el reporte");
      report = (ReportService.Report) session.getAttribute("reportSnapshot");
    } else report = reports.read(type, from, to);
    try (Workbook book = new XSSFWorkbook()) {
      XSSFSheet sheet = (XSSFSheet) book.createSheet(report.sheet());
      CellStyle header = book.createCellStyle();
      Font bold = book.createFont();
      bold.setBold(true);
      bold.setColor(IndexedColors.WHITE.getIndex());
      header.setFont(bold);
      header.setFillForegroundColor(IndexedColors.DARK_TEAL.getIndex());
      header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
      header.setVerticalAlignment(VerticalAlignment.CENTER);
      header.setWrapText(true);
      CellStyle money = book.createCellStyle();
      money.setDataFormat(book.createDataFormat().getFormat("#,##0.00"));
      CellStyle date = book.createCellStyle();
      date.setDataFormat(book.createDataFormat().getFormat("dd/mm/yyyy hh:mm"));
      Row titles = sheet.createRow(0);
      titles.setHeightInPoints(30);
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
      // Excel exige al menos una fila de datos para una tabla, incluso sin resultados.
      if (n == 1) sheet.createRow(n++);
      var table =
          sheet.createTable(
              new AreaReference(
                  new CellReference(0, 0),
                  new CellReference(n - 1, report.keys().size() - 1),
                  SpreadsheetVersion.EXCEL2007));
      table.setName("ReporteRinconcito");
      table.setDisplayName("ReporteRinconcito");
      table.getCTTable().addNewAutoFilter().setRef(table.getCTTable().getRef());
      table.setStyleName("TableStyleMedium2");
      var tableStyle = (XSSFTableStyleInfo) table.getStyle();
      tableStyle.setShowRowStripes(true);
      tableStyle.setShowColumnStripes(false);
      sheet.setDisplayGridlines(false);
      if (!report.moneyKey().isEmpty()) {
        CellStyle totalStyle = book.createCellStyle();
        totalStyle.cloneStyleFrom(money);
        Font totalFont = book.createFont();
        totalFont.setBold(true);
        totalStyle.setFont(totalFont);
        totalStyle.setBorderTop(BorderStyle.THIN);
        totalStyle.setTopBorderColor(IndexedColors.DARK_TEAL.getIndex());
        Row total = sheet.createRow(n);
        total.setHeightInPoints(24);
        int col = report.keys().indexOf(report.moneyKey());
        Cell label = total.createCell(Math.max(0, col - 1));
        label.setCellValue("TOTAL (" + report.rows().size() + " registros)");
        label.setCellStyle(totalStyle);
        Cell c = total.createCell(col);
        c.setCellValue(report.total().doubleValue());
        c.setCellStyle(totalStyle);
      }
      sheet.createFreezePane(0, 1);
      for (int i = 0; i < report.keys().size(); i++) {
        // Unidades de 1/256 de carácter; no medir fuentes del sistema (Railway/Linux).
        int width =
            switch (report.keys().get(i)) {
              case "nombre", "producto", "proveedor" -> 40;
              case "fecha", "fecha_pago" -> 24;
              case "codigo", "guia", "pedido", "estado", "tipo_pago" -> 24;
              default -> 20;
            };
        // La columna anterior al importe también contiene la etiqueta del total.
        if (!report.moneyKey().isEmpty() && i == report.keys().indexOf(report.moneyKey()) - 1)
          width = Math.max(width, 28);
        sheet.setColumnWidth(i, width * 256);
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
