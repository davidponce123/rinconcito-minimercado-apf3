package pe.utp.rinconcito.domain;

import java.io.Serializable;
import java.security.Principal;

/** Identidad mínima de sesión; nunca contiene contraseña ni hash. */
public record SessionUser(long id, String name, String role) implements Principal, Serializable {
  @Override
  public String getName() {
    return name;
  }

  public boolean isAdmin() {
    return "ADMIN".equals(role);
  }
}
