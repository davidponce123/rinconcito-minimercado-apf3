package pe.utp.rinconcito.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import pe.utp.rinconcito.dao.IdentityDao;
import pe.utp.rinconcito.security.PasswordHasher;
import pe.utp.rinconcito.security.SessionFilter;

/** Seguridad HTTP propia: no requiere Spring Security. */
@Configuration
public class SecurityConfig {
  @Bean
  public PasswordHasher passwordEncoder() {
    return new PasswordHasher();
  }

  @Bean
  public SessionFilter sessionFilter(IdentityDao identities) {
    return new SessionFilter(identities);
  }
}
