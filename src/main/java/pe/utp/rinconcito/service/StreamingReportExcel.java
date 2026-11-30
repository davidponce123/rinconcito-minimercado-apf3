package pe.utp.rinconcito.service;

import jakarta.servlet.http.HttpServletResponse;
import java.io.*;
import java.math.BigDecimal;
import java.nio.file.*;
import java.time.LocalDate;
import org.apache.poi.ss.SpreadsheetVersion;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.*;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.*;

/** Exportación con cursor JDBC y ventana de 100 filas; sin medir fuentes del servidor. */
public final class StreamingReportExcel {
  private StreamingReportExcel() {}

  private static final class FontFallback extends org.apache.poi.ss.util.SheetUtil {
    static void enable() {
      setIgnoreMissingFontSystem(true);
    }
  }

  public static void write(
      ReportService service,
      String type,
      LocalDate from,
      LocalDate to,
      String q,
      long category,
      HttpServletResponse response)
      throws IOException {
    write(service, type, from, to, q, category, "", response);
  }

  public static void write(
      ReportService service,
      String type,
      LocalDate from,
      LocalDate to,
      String q,
      long category,
      String movementType,
      HttpServletResponse response)
      throws IOException {
    write(service, type, from, to, q, category, movementType, "", response);
  }

  /** Exporta con los mismos filtros de la vista previa (tipo de movimiento y estado). */
  public static void write(
      ReportService service,
      String type,
      LocalDate from,
      LocalDate to,
      String q,
      long category,
      String movementType,
      String status,
      HttpServletResponse response)
      throws IOException {
    FontFallback.enable();
    var info = service.metadata(type, from, to);
    Path file = Files.createTempFile("rinconcito-report-", ".xlsx");
    try {
      var template = new XSSFWorkbook();
      var raw = template.createSheet(info.sheet());
      var header = template.createCellStyle();
      var font = template.createFont();
      font.setBold(true);
      font.setColor(IndexedColors.WHITE.getIndex());
      header.setFont(font);
      header.setFillForegroundColor(IndexedColors.DARK_TEAL.getIndex());
      header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
      var titles = raw.createRow(0);
      titles.setHeightInPoints(30);
      for (int i = 0; i < info.headers().size(); i++) {
        var cell = titles.createCell(i);
        cell.setCellValue(info.headers().get(i));
        cell.setCellStyle(header);
        raw.setColumnWidth(
            i, 256 * (info.keys().get(i).matches("nombre|producto|proveedor|motivo") ? 40 : 24));
      }
      var table =
          raw.createTable(
              new AreaReference(
                  new CellReference(0, 0),
                  new CellReference(1, info.keys().size() - 1),
                  SpreadsheetVersion.EXCEL2007));
      table.setName("ReporteRinconcito");
      table.setDisplayName("ReporteRinconcito");
      table.setStyleName("TableStyleMedium2");
      ((XSSFTableStyleInfo) table.getStyle()).setShowRowStripes(true);
      raw.createFreezePane(0, 1);
      raw.setDisplayGridlines(false);
      try (var book = new SXSSFWorkbook(template, 100, true, false)) {
        var sheet = book.getSheetAt(0);
        var money = book.createCellStyle();
        money.setDataFormat(book.createDataFormat().getFormat("#,##0.00"));
        var date = book.createCellStyle();
        date.setDataFormat(book.createDataFormat().getFormat("dd/mm/yyyy hh:mm"));
        int[] n = {1};
        BigDecimal[] total = {BigDecimal.ZERO};
        java.util.function.Consumer<java.util.Map<String, Object>> sink =
            record -> {
              if (n[0] >= 1048575)
                throw new IllegalArgumentException(
                    "El resultado supera la capacidad de una hoja XLSX; reduce los filtros");
              var row = sheet.createRow(n[0]++);
              for (int i = 0; i < info.keys().size(); i++) {
                String key = info.keys().get(i);
                Object value = record.get(key);
                var cell = row.createCell(i);
                if (value instanceof java.util.Date d) {
                  cell.setCellValue(d);
                  cell.setCellStyle(date);
                } else if (value instanceof Number v) {
                  cell.setCellValue(v.doubleValue());
                  if (key.equals(info.moneyKey()) || key.equals("precio") || key.equals("costo"))
                    cell.setCellStyle(money);
                } else cell.setCellValue(value == null ? "" : value.toString());
              }
              if (!info.moneyKey().isEmpty()
                  && record.get(info.moneyKey()) != null
                  && !"ANULADO".equals(record.get("estado")))
                total[0] = total[0].add(new BigDecimal(record.get(info.moneyKey()).toString()));
            };
        service.stream(type, info.from(), info.to(), q, category, movementType, status, sink);
        int count = n[0] - 1;
        if (count == 0) sheet.createRow(n[0]++);
        String ref =
            new AreaReference(
                    new CellReference(0, 0),
                    new CellReference(n[0] - 1, info.keys().size() - 1),
                    SpreadsheetVersion.EXCEL2007)
                .formatAsString();
        table.getCTTable().setRef(ref);
        table.getCTTable().addNewAutoFilter().setRef(ref);
        if (!info.moneyKey().isEmpty()) {
          var style = book.createCellStyle();
          style.cloneStyleFrom(money);
          var bold = book.createFont();
          bold.setBold(true);
          style.setFont(bold);
          style.setBorderTop(BorderStyle.THIN);
          var row = sheet.createRow(n[0]);
          int col = info.keys().indexOf(info.moneyKey());
          var label = row.createCell(Math.max(0, col - 1));
          label.setCellValue("TOTAL (" + count + " registros)");
          label.setCellStyle(style);
          var value = row.createCell(col);
          value.setCellValue(total[0].doubleValue());
          value.setCellStyle(style);
        }
        try (var output = Files.newOutputStream(file)) {
          book.write(output);
        }
      }
      response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
      response.setHeader(
          "Content-Disposition", "attachment; filename=rinconcito_" + type + ".xlsx");
      response.setContentLengthLong(Files.size(file));
      Files.copy(file, response.getOutputStream());
    } finally {
      Files.deleteIfExists(file);
    }
  }
}
