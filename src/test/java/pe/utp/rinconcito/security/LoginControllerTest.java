package pe.utp.rinconcito.security;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import pe.utp.rinconcito.controller.LoginController;
import pe.utp.rinconcito.dao.IdentityDao;
import pe.utp.rinconcito.domain.SessionUser;

class LoginControllerTest {
  @Test
  void validLoginChangesSessionAndLogoutInvalidatesIt() {
    var dao = mock(IdentityDao.class);
    var hasher = new PasswordHasher();
    var user = new SessionUser(1, "admin", "ADMIN");
    when(dao.credentials("admin"))
        .thenReturn(
            Optional.of(new IdentityDao.Credentials(user, hasher.encode("PruebaSegura123"))));
    var controller = new LoginController(dao, hasher);
    var request = new MockHttpServletRequest();
    String old = request.getSession().getId();
    assertEquals("redirect:/dashboard", controller.login("admin", "PruebaSegura123", request));
    assertNotEquals(old, request.getSession().getId());
    assertEquals(user, request.getSession().getAttribute(SessionFilter.USER));
    assertEquals("redirect:/login?logout", controller.logout(request));
    assertNull(request.getSession(false));
  }

  @Test
  void wrongPasswordNeverCreatesAuthenticatedSession() {
    var dao = mock(IdentityDao.class);
    var hasher = new PasswordHasher();
    when(dao.credentials("admin"))
        .thenReturn(
            Optional.of(
                new IdentityDao.Credentials(
                    new SessionUser(1, "admin", "ADMIN"), hasher.encode("PruebaSegura123"))));
    var request = new MockHttpServletRequest();
    assertEquals(
        "redirect:/login?error",
        new LoginController(dao, hasher).login("admin", "incorrecta", request));
    assertNull(request.getSession().getAttribute(SessionFilter.USER));
  }
}
