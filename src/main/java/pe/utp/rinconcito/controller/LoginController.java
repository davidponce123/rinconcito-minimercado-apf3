package pe.utp.rinconcito.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import pe.utp.rinconcito.dao.IdentityDao;
import pe.utp.rinconcito.security.PasswordHasher;
import pe.utp.rinconcito.security.SessionFilter;

@Controller
public class LoginController {
  private final IdentityDao identities;
  private final PasswordHasher hasher;

  public LoginController(IdentityDao identities, PasswordHasher hasher) {
    this.identities = identities;
    this.hasher = hasher;
  }

  @PostMapping("/login")
  public String login(
      @RequestParam String username, @RequestParam String password, HttpServletRequest request) {
    var credentials = identities.credentials(username);
    if (credentials.isEmpty() || !hasher.matches(password, credentials.get().hash())) {
      LoggerFactory.getLogger(getClass()).warn("Inicio de sesión rechazado");
      return "redirect:/login?error";
    }
    request.getSession().invalidate();
    var session = request.getSession(true);
    session.setAttribute(SessionFilter.USER, credentials.get().user());
    SessionFilter.token(session);
    LoggerFactory.getLogger(getClass())
        .info("Inicio de sesión: usuarioId={}", credentials.get().user().id());
    return "redirect:/dashboard";
  }

  @PostMapping("/logout")
  public String logout(HttpServletRequest request) {
    request.getSession().invalidate();
    LoggerFactory.getLogger(getClass()).info("Sesión finalizada");
    return "redirect:/login?logout";
  }
}
