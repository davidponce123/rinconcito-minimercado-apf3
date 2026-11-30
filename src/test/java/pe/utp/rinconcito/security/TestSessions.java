package pe.utp.rinconcito.security;

import org.springframework.test.web.servlet.request.RequestPostProcessor;
import pe.utp.rinconcito.domain.SessionUser;

/** Sesiones sintéticas; IdentityDao se simula explícitamente en cada prueba MVC. */
public class TestSessions {
  public record UserRequest(String name, String role) implements RequestPostProcessor {
    public UserRequest roles(String role) {
      return new UserRequest(name, role);
    }

    public org.springframework.mock.web.MockHttpServletRequest postProcessRequest(
        org.springframework.mock.web.MockHttpServletRequest request) {
      request
          .getSession()
          .setAttribute(
              SessionFilter.USER, new SessionUser("ADMIN".equals(role) ? 1 : 2, name, role));
      return request;
    }
  }

  public static UserRequest user(String name) {
    return new UserRequest(name, "CAJERO");
  }

  public static RequestPostProcessor csrf() {
    return request -> {
      request.addParameter("_csrf", SessionFilter.token(request.getSession()));
      return request;
    };
  }
}
