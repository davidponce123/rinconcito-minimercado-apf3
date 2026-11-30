package pe.utp.rinconcito.dao;

import java.util.Optional;
import pe.utp.rinconcito.domain.SessionUser;

public interface IdentityDao {
  record Credentials(SessionUser user, String hash) {}

  Optional<Credentials> credentials(String username);

  Optional<SessionUser> active(long id);
}
