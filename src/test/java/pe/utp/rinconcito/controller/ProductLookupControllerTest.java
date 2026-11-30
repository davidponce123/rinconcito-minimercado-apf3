package pe.utp.rinconcito.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pe.utp.rinconcito.config.SecurityConfig;
import pe.utp.rinconcito.dao.IdentityDao;
import pe.utp.rinconcito.dao.jdbc.SearchDao;
import pe.utp.rinconcito.domain.SessionUser;
import pe.utp.rinconcito.security.SessionFilter;
import pe.utp.rinconcito.service.ProductLookupService;

@WebMvcTest(ProductLookupController.class)
@Import({SecurityConfig.class, ProductLookupService.class})
class ProductLookupControllerTest {
  @Autowired MockMvc mvc;
  @MockitoBean IdentityDao identities;
  @MockitoBean SearchDao dao;

  MockHttpSession session(String role) {
    var user = new SessionUser(1, "prueba", role);
    when(identities.active(1)).thenReturn(Optional.of(user));
    var session = new MockHttpSession();
    session.setAttribute(SessionFilter.USER, user);
    return session;
  }

  @Test
  void shortTermsDoNotQuery() throws Exception {
    mvc.perform(get("/api/products/search").session(session("CAJERO")).param("q", " a "))
        .andExpect(status().isOk())
        .andExpect(content().json("[]"));
    verifyNoInteractions(dao);
  }

  @Test
  void bothRolesCanSearchTwoLettersButNotOtherRoles() throws Exception {
    when(dao.available("le")).thenReturn(List.of(Map.of("id", 1, "name", "Leche", "price", 4.50)));
    for (String role : List.of("ADMIN", "CAJERO")) {
      mvc.perform(get("/api/products/search").session(session(role)).param("q", " le "))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$[0].name").value("Leche"));
    }
    mvc.perform(get("/api/products/search").session(session("OTRO")).param("q", "le"))
        .andExpect(status().isForbidden());
    verify(dao, times(2)).available("le");
  }

  @Test
  void anonymousAndExpiredUsersCannotSearch() throws Exception {
    mvc.perform(get("/api/products/search").param("q", "le")).andExpect(redirectedUrl("/login"));
    var s = session("CAJERO");
    when(identities.active(1)).thenReturn(Optional.empty());
    mvc.perform(get("/api/products/search").session(s)).andExpect(redirectedUrl("/login?expired"));
    verifyNoInteractions(dao);
  }

  @Test
  void rejectsUnboundedTerms() {
    assertThrows(
        IllegalArgumentException.class, () -> new ProductLookupService(dao).search("a".repeat(81)));
    verifyNoInteractions(dao);
  }
}
