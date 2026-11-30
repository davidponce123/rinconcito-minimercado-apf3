package pe.utp.rinconcito.security;

import at.favre.lib.crypto.bcrypt.BCrypt;
import java.nio.charset.StandardCharsets;

/** BCrypt independiente de Spring Security; compatible con los hashes existentes $2a$. */
public class PasswordHasher {
  public String encode(String password) {
    if (password == null
        || password.length() < 12
        || password.getBytes(StandardCharsets.UTF_8).length > 72)
      throw new IllegalArgumentException(
          "La contraseña debe tener al menos 12 caracteres y como máximo 72 bytes UTF-8");
    return BCrypt.withDefaults().hashToString(12, password.toCharArray());
  }

  public boolean matches(String password, String hash) {
    if (password == null || hash == null) return false;
    try {
      return BCrypt.verifyer().verify(password.toCharArray(), hash).verified;
    } catch (IllegalArgumentException e) {
      return false;
    }
  }
}
