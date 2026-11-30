package pe.utp.rinconcito.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import pe.utp.rinconcito.dao.IdentityDao;
import pe.utp.rinconcito.domain.SessionUser;

@Service
public class AccessService {
  private final IdentityDao identities;

  public AccessService(IdentityDao identities) {
    this.identities = identities;
  }

  public SessionUser admin(String login) {
    SessionUser user =
        identities
            .credentials(login)
            .map(IdentityDao.Credentials::user)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN));
    if (!user.isAdmin()) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    return user;
  }
}
