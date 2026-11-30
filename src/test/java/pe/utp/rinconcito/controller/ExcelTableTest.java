package pe.utp.rinconcito.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.*;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import pe.utp.rinconcito.dao.InventoryDao;
import pe.utp.rinconcito.dao.jdbc.ReportDao;
import pe.utp.rinconcito.service.ReportService;

class ExcelTableTest {
  @ParameterizedTest
  @CsvSource({
    "inventory,false",
    "sales,false",
    "slow,false",
    "orders,false",
    "receipts,false",
    "slow-moving,false",
    "inventory,true",
    "sales,true",
    "slow,true",
    "orders,true",
    "receipts,true"
  })
  void tablesExportWithoutFontMeasurements(String route, boolean empty) throws Exception {
    String type = route.equals("slow-moving") ? "slow" : route;
    // Metadatos reales; los DAO simulados no abren conexiones a PostgreSQL.
    var metadata =
        new ReportService(mock(ReportDao.class), mock(InventoryDao.class))
            .read(type, LocalDate.of(2026, 5, 1), LocalDate.of(2026, 5, 31));
    Map<String, Object> row = new LinkedHashMap<>();
    for (String key : metadata.keys()) {
      row.put(
          key,
          switch (key) {
            case "fecha", "fecha_pago" -> Timestamp.valueOf("2026-05-02 10:00:00");
            case "precio", "costo", "subtotal", "total", "valor_estimado" ->
                new BigDecimal("12.30");
            case "id",
                "id_venta",
                "id_producto",
                "stock",
                "stock_actual",
                "cantidad",
                "minimo",
                "dias" ->
                2;
            default -> "Producto de prueba con tilde: café";
          });
    }
    var report =
        new ReportService.Report(
            type,
            metadata.sheet(),
            metadata.headers(),
            metadata.keys(),
            empty ? List.of() : List.of(row),
            empty ? BigDecimal.ZERO : new BigDecimal("12.30"),
            metadata.moneyKey(),
            metadata.from(),
            metadata.to());
    var service = mock(ReportService.class);
    when(service.metadata(type, null, null)).thenReturn(report);
    doAnswer(
        call -> {
          java.util.function.Consumer<Map<String, Object>> sink = call.getArgument(7);
          report.rows().forEach(sink);
          return null;
        })
        .when(service)
        .stream(eq(type), any(), any(), anyString(), anyLong(), anyString(), anyString(), any());
    var response = new MockHttpServletResponse();
    // Cualquier medición POI que requiera fuentes reproduce un servidor sin Fontconfig.
    try (var fontMeasurements =
        mockConstruction(
            java.awt.font.TextLayout.class,
            (layout, context) ->
                when(layout.getAdvance())
                    .thenThrow(new RuntimeException("Fontconfig head is null")))) {
      new ReportsController(service)
          .excel(route, null, null, null, new MockHttpSession(), response);
      assertFalse(fontMeasurements.constructed().isEmpty());
    }
    assertTrue(response.getContentAsByteArray().length > 0);
    try (var book = new XSSFWorkbook(new ByteArrayInputStream(response.getContentAsByteArray()))) {
      var sheet = book.getSheetAt(0);
      assertEquals(metadata.sheet(), sheet.getSheetName());
      assertEquals(1, sheet.getTables().size());
      var table = sheet.getTables().getFirst();
      assertEquals("ReporteRinconcito", table.getName());
      assertEquals(table.getCTTable().getRef(), table.getCTTable().getAutoFilter().getRef());
      assertEquals(metadata.keys().size(), table.getColumnCount());
      assertEquals(1, table.getEndRowIndex());
      assertTrue(((XSSFTableStyleInfo) table.getStyle()).isShowRowStripes());
      assertEquals(1, sheet.getPaneInformation().getHorizontalSplitPosition());
      for (int i = 0; i < metadata.keys().size(); i++) {
        assertEquals(metadata.headers().get(i), sheet.getRow(0).getCell(i).getStringCellValue());
        assertTrue(
            book.getFontAt(sheet.getRow(0).getCell(i).getCellStyle().getFontIndex()).getBold());
        assertTrue(sheet.getColumnWidth(i) >= 20 * 256);
        assertTrue(sheet.getColumnWidth(i) <= 40 * 256);
        if (!empty) {
          var cell = sheet.getRow(1).getCell(i);
          Object expected = row.get(metadata.keys().get(i));
          if (expected instanceof Number number)
            assertEquals(number.doubleValue(), cell.getNumericCellValue());
          else if (expected instanceof Date) assertTrue(DateUtil.isCellDateFormatted(cell));
          else assertEquals(expected, cell.getStringCellValue());
        }
      }
      if (!report.moneyKey().isEmpty()) {
        var total = sheet.getRow(2).getCell(report.keys().indexOf(report.moneyKey()));
        assertEquals(report.total().doubleValue(), total.getNumericCellValue());
        assertEquals("#,##0.00", total.getCellStyle().getDataFormatString());
      }
    }
  }
}
