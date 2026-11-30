package pe.utp.rinconcito.controller;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static pe.utp.rinconcito.security.TestSessions.*;

import java.util.*;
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

@WebMvcTest(ReportsPreviewController.class)
@Import(SecurityConfig.class)
class ReportsPreviewControllerTest {
  @Autowired MockMvc mvc;
  @MockitoBean IdentityDao identities;
  @MockitoBean ReportService reports;
  @MockitoBean pe.utp.rinconcito.dao.ProductDao products;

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

  @Test
  void previewRendersDataAndStoresSnapshot() throws Exception {
    when(reports.page(eq("sales"), any(), any(), anyString(), anyLong(), anyString(), anyString(), anyInt()))
        .thenReturn(ReportsControllerTest.data("sales"));
    mvc.perform(get("/reports").param("type", "sales").with(user("admin").roles("ADMIN")))
        .andExpect(status().isOk())
        .andExpect(view().name("reports-preview"))
        .andExpect(model().attributeExists("snapshot", "report", "items"))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("<td>EFECTIVO</td>")))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("<td>YAPE</td>")))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("<td>0.20</td>")));
  }

  @Test
  void invalidRangeIsExplained() throws Exception {
    when(reports.page(anyString(), any(), any(), anyString(), anyLong(), anyString(), anyString(), anyInt()))
        .thenThrow(new IllegalArgumentException("Rango inválido"));
    mvc.perform(get("/reports").with(user("admin").roles("ADMIN")))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Rango inválido")));
  }

  @Test
  void cashierCannotAccessPreview() throws Exception {
    mvc.perform(get("/reports").with(user("cajero").roles("CAJERO")))
        .andExpect(status().isForbidden());
    verifyNoInteractions(reports);
  }
}
