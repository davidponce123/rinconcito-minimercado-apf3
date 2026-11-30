package pe.utp.rinconcito.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static pe.utp.rinconcito.security.TestSessions.*;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pe.utp.rinconcito.config.SecurityConfig;
import pe.utp.rinconcito.dao.IdentityDao;
import pe.utp.rinconcito.domain.SessionUser;
import pe.utp.rinconcito.service.ReportService;

@WebMvcTest(ReportsController.class)
@Import(SecurityConfig.class)
class ReportsControllerTest {
  @Autowired MockMvc mvc;
  @MockitoBean IdentityDao identities;
  @MockitoBean ReportService reports;

  @BeforeEach
  void setup() {
    when(identities.active(anyLong()))
        .thenAnswer(
            i -> {
              long id = i.getArgument(0);
              return Optional.of(
                  new SessionUser(id, id == 1 ? "admin" : "cajero", id == 1 ? "ADMIN" : "CAJERO"));
            });
  }

  static ReportService.Report data(String type) {
    return new ReportService.Report(
        type,
        "Ventas pagadas",
        List.of("Venta", "Fecha de pago", "Forma de pago", "Total S/"),
        List.of("id_venta", "date", "method", "total"),
        List.of(
            Map.of(
                "id_venta",
                1L,
                "date",
                java.sql.Timestamp.valueOf("2026-05-02 10:00:00"),
                "method",
                "EFECTIVO",
                "total",
                new BigDecimal("0.10")),
            Map.of("id_venta", 2L, "method", "YAPE", "total", new BigDecimal("0.20"))),
        new BigDecimal("0.30"),
        "total",
        LocalDate.of(2026, 5, 1),
        LocalDate.of(2026, 5, 31));
  }

  @Test
  void exportIsRealXlsxWithNumericMoneyDatesAndExactTotal() throws Exception {
    when(reports.metadata(eq("sales"), any(), any())).thenReturn(data("sales"));
    doAnswer(
        call -> {
          java.util.function.Consumer<Map<String, Object>> sink = call.getArgument(7);
          data("sales").rows().forEach(sink);
          return null;
        })
        .when(reports)
        .stream(eq("sales"), any(), any(), anyString(), anyLong(), anyString(), anyString(), any());
    var result =
        mvc.perform(get("/reports/sales.xlsx").with(user("admin").roles("ADMIN")))
            .andExpect(status().isOk())
            .andExpect(
                content()
                    .contentType(
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
            .andReturn();
    try (var book =
        new XSSFWorkbook(new ByteArrayInputStream(result.getResponse().getContentAsByteArray()))) {
      var sheet = book.getSheetAt(0);
      assertEquals(0.30, sheet.getRow(3).getCell(3).getNumericCellValue(), 0.0000001);
      assertTrue(
          org.apache.poi.ss.usermodel.DateUtil.isCellDateFormatted(sheet.getRow(1).getCell(1)));
      assertEquals("Total S/", sheet.getRow(0).getCell(3).getStringCellValue());
    }
  }

  @Test
  void downloadUsesPreviewSnapshotWithoutQueryingAgain() throws Exception {
    var session = new org.springframework.mock.web.MockHttpSession();
    session.setAttribute("reportToken", "snapshot");
    session.setAttribute("reportSnapshot", data("sales"));
    mvc.perform(
            get("/reports/sales.xlsx")
                .session(session)
                .param("snapshot", "snapshot")
                .with(user("admin").roles("ADMIN")))
        .andExpect(status().isOk());
    verifyNoInteractions(reports);
  }

  @Test
  void expiredSnapshotRejected() throws Exception {
    mvc.perform(
            get("/reports/sales.xlsx")
                .param("snapshot", "expired")
                .with(user("admin").roles("ADMIN")))
        .andExpect(status().isBadRequest());
    verifyNoInteractions(reports);
  }

  @Test
  void cashierCannotDownloadAnyReport() throws Exception {
    for (String type : List.of("sales", "inventory", "slow-moving", "orders", "receipts"))
      mvc.perform(get("/reports/" + type + ".xlsx").with(user("cajero").roles("CAJERO")))
          .andExpect(status().isForbidden());
    verifyNoInteractions(reports);
  }

  @Test
  void anonymousRedirects() throws Exception {
    mvc.perform(get("/reports/inventory.xlsx")).andExpect(redirectedUrl("/login"));
  }
}
