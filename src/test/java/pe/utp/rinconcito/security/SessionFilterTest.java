package pe.utp.rinconcito.security;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import pe.utp.rinconcito.dao.IdentityDao;
import pe.utp.rinconcito.domain.SessionUser;

class SessionFilterTest {
  @Test
  void lookupPermissionIsExactAndReadOnlyForCashiers() throws Exception {
    var dao = mock(IdentityDao.class);
    var user = new SessionUser(1, "caja", "CAJERO");
    when(dao.active(1)).thenReturn(Optional.of(user));
    for (String path : new String[] {"/api/products/search", "/api/products/search/delete"}) {
      for (String method : new String[] {"GET", "POST"}) {
        var request = new MockHttpServletRequest(method, path);
        request.getSession().setAttribute(SessionFilter.USER, user);
        request.addParameter("_csrf", SessionFilter.token(request.getSession()));
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();
        new SessionFilter(dao).doFilter(request, response, chain);
        if (method.equals("GET") && path.equals("/api/products/search")) {
          assertNotNull(chain.getRequest());
        } else {
          assertEquals(403, response.getStatus());
          assertNull(chain.getRequest());
        }
      }
    }
  }

  @Test
  void cashierCannotAccessUsersOrEditSalesEvenWithCsrf() throws Exception {
    for (String path : new String[] {"/users", "/sales/1/update", "/receipts", "/products/stock"}) {
      var dao = mock(IdentityDao.class);
      var user = new SessionUser(1, "caja", "CAJERO");
      when(dao.active(1)).thenReturn(Optional.of(user));
      var request = new MockHttpServletRequest("POST", path);
      request.getSession().setAttribute(SessionFilter.USER, user);
      request.addParameter("_csrf", SessionFilter.token(request.getSession()));
      var response = new MockHttpServletResponse();
      var chain = new MockFilterChain();
      new SessionFilter(dao).doFilter(request, response, chain);
      assertEquals(403, response.getStatus());
      assertNull(chain.getRequest());
    }
  }

  @Test
  void anonymousRedirectsAndInactiveSessionIsInvalidated() throws Exception {
    var dao = mock(IdentityDao.class);
    var request = new MockHttpServletRequest("GET", "/users");
    var response = new MockHttpServletResponse();
    new SessionFilter(dao).doFilter(request, response, new MockFilterChain());
    assertEquals("/login", response.getRedirectedUrl());
    var session = new MockHttpSession();
    session.setAttribute(SessionFilter.USER, new SessionUser(1, "admin", "ADMIN"));
    request = new MockHttpServletRequest("GET", "/users");
    request.setSession(session);
    response = new MockHttpServletResponse();
    when(dao.active(1)).thenReturn(Optional.empty());
    new SessionFilter(dao).doFilter(request, response, new MockFilterChain());
    assertTrue(session.isInvalid());
  }

  @Test
  void loginAndAuthenticatedWritesRequireCsrf() throws Exception {
    for (String path : new String[] {"/login", "/sales"}) {
      var dao = mock(IdentityDao.class);
      var user = new SessionUser(1, "caja", "CAJERO");
      when(dao.active(1)).thenReturn(Optional.of(user));
      var request = new MockHttpServletRequest("POST", path);
      request.getSession().setAttribute(SessionFilter.USER, user);
      var response = new MockHttpServletResponse();
      new SessionFilter(dao).doFilter(request, response, new MockFilterChain());
      assertEquals(403, response.getStatus());
    }
  }
}
