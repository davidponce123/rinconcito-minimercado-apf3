package pe.utp.rinconcito.controller;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static pe.utp.rinconcito.security.TestSessions.*;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pe.utp.rinconcito.config.SecurityConfig;
import pe.utp.rinconcito.dao.ProductDao;
import pe.utp.rinconcito.service.SalesService;

@WebMvcTest(OperationsController.class)
@Import(SecurityConfig.class)
class ReceiptControllerTest {
  @Autowired MockMvc mvc;
  @MockitoBean pe.utp.rinconcito.dao.IdentityDao identities;

  @org.junit.jupiter.api.BeforeEach
  void identitySessions() {
    org.mockito.Mockito.when(identities.active(org.mockito.ArgumentMatchers.anyLong()))
        .thenAnswer(
            invocation -> {
              long id = invocation.getArgument(0);
              return java.util.Optional.of(
                  new pe.utp.rinconcito.domain.SessionUser(
                      id, id == 1 ? "admin" : "cajero", id == 1 ? "ADMIN" : "CAJERO"));
            });
  }

  @MockitoBean ProductDao products;
  @MockitoBean pe.utp.rinconcito.dao.jdbc.SearchDao search;
  @MockitoBean JdbcTemplate jdbc;
  @MockitoBean pe.utp.rinconcito.service.ReceiptSubmissionService receiving;
  @MockitoBean SalesService sales;
  @MockitoBean pe.utp.rinconcito.dao.jdbc.OperationQueries queries;
  @MockitoBean pe.utp.rinconcito.service.SaleSubmissionService submissions;

  private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder receipt() {
    return post("/receipts")
        .with(user("admin").roles("ADMIN"))
        .with(csrf())
        .param("supplierId", "4")
        .param("requestId", "00000000-0000-0000-0000-000000000001")
        .param("productId", "8")
        .param("quantity", "3")
        .param("cost", "3.50");
  }

  @Test
  void rejectsMissingQuantityWithoutCallingService() throws Exception {
    mvc.perform(
            post("/receipts")
                .with(user("admin").roles("ADMIN"))
                .with(csrf())
                .param("supplierId", "4")
                .param("requestId", "00000000-0000-0000-0000-000000000001")
                .param("productId", "8", "9")
                .param("quantity", "3", "")
                .param("cost", "3.50", "2.00"))
        .andExpect(status().is3xxRedirection())
        .andExpect(redirectedUrl("/receipts/new"))
        .andExpect(flash().attributeExists("error"));
    verifyNoInteractions(receiving);
  }

  @Test
  void rejectsDatesThatDoNotMatchTheLots() throws Exception {
    mvc.perform(receipt().param("expiry", "2030-01-01", "2031-01-01"))
        .andExpect(redirectedUrl("/receipts/new"))
        .andExpect(flash().attributeExists("error"));
    verifyNoInteractions(receiving);
  }

  @Test
  void reportsDuplicateGuideWithoutDatabaseDetails() throws Exception {
    when(receiving.confirm(anyLong(), anyList(), anyString(), any(java.util.UUID.class)))
        .thenThrow(new DuplicateKeyException("private SQL details"));
    mvc.perform(receipt())
        .andExpect(redirectedUrl("/receipts/new"))
        .andExpect(flash().attribute("error", "La guía ya está registrada para este proveedor"));
  }

  @Test
  void reportsOtherIntegrityErrorsWithoutDatabaseDetails() throws Exception {
    when(receiving.confirm(anyLong(), anyList(), anyString(), any(java.util.UUID.class)))
        .thenThrow(new DataIntegrityViolationException("private SQL details"));
    mvc.perform(receipt())
        .andExpect(redirectedUrl("/receipts/new"))
        .andExpect(
            flash()
                .attribute(
                    "error", "No se pudo registrar la recepción; revisa los datos de los lotes"));
  }

  @Test
  void acceptsAnOptionalExpiration() throws Exception {
    when(receiving.confirm(anyLong(), anyList(), anyString(), any(java.util.UUID.class)))
        .thenReturn(18L);
    mvc.perform(receipt())
        .andExpect(redirectedUrl("/receipts"))
        .andExpect(flash().attributeExists("success"));
    verify(receiving)
        .confirm(
            eq(4L),
            argThat(
                lines ->
                    lines.size() == 1
                        && lines.get(0).quantity() == 3
                        && lines.get(0).expiration() == null),
            eq("admin"),
            any(java.util.UUID.class));
  }

  @Test
  void acceptsABlankExpirationField() throws Exception {
    mvc.perform(receipt().param("expiry", "")).andExpect(redirectedUrl("/receipts"));
  }

  @Test
  void rejectsAnInvalidDateWithoutCallingService() throws Exception {
    mvc.perform(receipt().param("expiry", "not-a-date"))
        .andExpect(redirectedUrl("/receipts/new"))
        .andExpect(flash().attributeExists("error"));
    verifyNoInteractions(receiving);
  }

  @Test
  void cashierCannotRegisterReceipts() throws Exception {
    mvc.perform(receipt().with(user("cajero").roles("CAJERO"))).andExpect(status().isForbidden());
    verifyNoInteractions(receiving);
  }

  @Test
  void receiptRequiresCsrf() throws Exception {
    mvc.perform(post("/receipts").with(user("admin").roles("ADMIN")))
        .andExpect(status().isForbidden());
    verifyNoInteractions(receiving);
  }

  @Test
  void anonymousCannotOpenReceiptForm() throws Exception {
    mvc.perform(get("/receipts/new")).andExpect(status().is3xxRedirection());
  }

  @Test
  void administratorCanRenderReceiptForm() throws Exception {
    mvc.perform(get("/receipts/new").with(user("admin").roles("ADMIN")))
        .andExpect(status().isOk())
        .andExpect(view().name("receipt-form"))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Lotes y cantidades")))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("max=\"99999999.99\"")));
  }
}
