package pe.utp.rinconcito.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.Principal;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Set;
import org.slf4j.LoggerFactory;
import org.springframework.web.filter.OncePerRequestFilter;
import pe.utp.rinconcito.dao.IdentityDao;
import pe.utp.rinconcito.domain.SessionUser;

/** Sesión, autorización por lista permitida y token CSRF en cada operación que modifica datos. */
public class SessionFilter extends OncePerRequestFilter {
  public static final String USER = "sessionUser";
  public static final String TOKEN = "csrfToken";
  private final IdentityDao identities;

  public SessionFilter(IdentityDao identities) {
    this.identities = identities;
  }

  public record Csrf(String parameterName, String token) {}

  public static String token(HttpSession session) {
    synchronized (session) {
      if (session.getAttribute(TOKEN) == null) {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        session.setAttribute(TOKEN, Base64.getUrlEncoder().withoutPadding().encodeToString(bytes));
      }
      return (String) session.getAttribute(TOKEN);
    }
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String path = request.getRequestURI().substring(request.getContextPath().length());
    response.setHeader("X-Content-Type-Options", "nosniff");
    response.setHeader("X-Frame-Options", "DENY");
    response.setHeader("Referrer-Policy", "same-origin");
    if (path.startsWith("/css/") || path.startsWith("/js/") || path.equals("/favicon.svg")) {
      chain.doFilter(request, response);
      return;
    }
    response.setHeader("Cache-Control", "no-store");
    HttpSession session = request.getSession();
    String expected = token(session);
    request.setAttribute("_csrf", new Csrf("_csrf", expected));
    SessionUser stored = (SessionUser) session.getAttribute(USER);
    SessionUser user = stored == null ? null : identities.active(stored.id()).orElse(null);
    if (user != null && !Set.of("ADMIN", "CAJERO").contains(user.role())) {
      session.invalidate();
      response.sendError(403);
      return;
    }
    if (stored != null && (user == null || !stored.equals(user))) {
      session.invalidate();
      response.sendRedirect(request.getContextPath() + "/login?expired");
      return;
    }
    boolean publicPath =
        path.equals("/login")
            || path.equals("/error")
            || (path.equals("/actuator/health") && request.getMethod().equals("GET"));
    if (user == null && !publicPath) {
      response.sendRedirect(request.getContextPath() + "/login");
      return;
    }
    if (!Set.of("GET", "HEAD", "OPTIONS").contains(request.getMethod())) {
      String supplied = request.getParameter("_csrf");
      if (supplied == null) supplied = request.getHeader("X-CSRF-TOKEN");
      if (supplied == null
          || !MessageDigest.isEqual(
              expected.getBytes(StandardCharsets.UTF_8),
              supplied.getBytes(StandardCharsets.UTF_8))) {
        response.sendError(403, "Solicitud no autorizada");
        return;
      }
    }
    if (user != null
        && !user.isAdmin()
        && !publicPath
        && !cashierAllowed(path, request.getMethod())) {
      LoggerFactory.getLogger(SessionFilter.class)
          .warn("Acceso denegado: usuarioId={} ruta={}", user.id(), path);
      response.sendError(403, "Acceso denegado");
      return;
    }
    SessionUser current = user;
    request.setAttribute("currentUser", current);
    chain.doFilter(
        new HttpServletRequestWrapper(request) {
          @Override
          public Principal getUserPrincipal() {
            return current;
          }

          @Override
          public String getRemoteUser() {
            return current == null ? null : current.name();
          }

          @Override
          public boolean isUserInRole(String role) {
            return current != null && role.equals(current.role());
          }
        },
        response);
  }

  private boolean cashierAllowed(String path, String method) {
    return ((method.equals("GET") || method.equals("HEAD"))
            && Set.of(
                    "/",
                    "/dashboard",
                    "/sales",
                    "/sales/new",
                    "/sales/products",
                    "/api/products/search",
                    "/inventory")
                .contains(path))
        || (method.equals("POST") && Set.of("/sales", "/logout").contains(path));
  }
}
