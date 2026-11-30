package pe.utp.rinconcito.dao.jdbc;

import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import pe.utp.rinconcito.dao.IdentityDao;
import pe.utp.rinconcito.domain.SessionUser;

@Repository
public class JdbcIdentityDao implements IdentityDao {
  private final JdbcTemplate jdbc;

  public JdbcIdentityDao(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public Optional<Credentials> credentials(String username) {
    return jdbc.query(
        "SELECT u.id_usuario,u.nombre_usuario,r.nombre,u.password_hash FROM usuario u JOIN rol r"
            + " USING(id_rol) WHERE u.nombre_usuario=? AND u.estado=true",
        rs ->
            rs.next()
                ? Optional.of(
                    new Credentials(
                        new SessionUser(rs.getLong(1), rs.getString(2), rs.getString(3)),
                        rs.getString(4)))
                : Optional.empty(),
        username);
  }

  public Optional<SessionUser> active(long id) {
    return jdbc.query(
        "SELECT u.id_usuario,u.nombre_usuario,r.nombre FROM usuario u JOIN rol r USING(id_rol)"
            + " WHERE u.id_usuario=? AND u.estado=true",
        rs ->
            rs.next()
                ? Optional.of(new SessionUser(rs.getLong(1), rs.getString(2), rs.getString(3)))
                : Optional.empty(),
        id);
  }
}
