package pe.utp.rinconcito.dao.jdbc;

import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Acceso parametrizado a usuarios, proveedores, configuración y auditoría. */
@Repository
public class AdminDao {
  private final JdbcTemplate jdbc;

  public AdminDao(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public List<Map<String, Object>> users() {
    return jdbc.queryForList(
        "SELECT u.id_usuario,u.nombre_usuario,u.nombre_completo,u.estado,r.nombre AS rol FROM"
            + " usuario u JOIN rol r USING(id_rol) ORDER BY u.id_usuario");
  }

  public void lockUsers() {
    jdbc.queryForList("SELECT id_usuario FROM usuario ORDER BY id_usuario FOR UPDATE");
  }

  public long admins() {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM usuario u JOIN rol r USING(id_rol) WHERE u.estado=true AND"
            + " r.nombre='ADMIN'",
        Long.class);
  }

  public Map<String, Object> user(long id) {
    return jdbc.queryForMap(
        "SELECT u.*,r.nombre AS rol FROM usuario u JOIN rol r USING(id_rol) WHERE id_usuario=?",
        id);
  }

  public long createUser(String username, String fullName, String hash, String role) {
    return jdbc.queryForObject(
        "INSERT INTO usuario(nombre_usuario,nombre_completo,password_hash,id_rol) SELECT"
            + " ?,?,?,id_rol FROM rol WHERE nombre=? RETURNING id_usuario",
        Long.class,
        username,
        fullName,
        hash,
        role);
  }

  public void updateUser(long id, String fullName, String role, boolean active, String hash) {
    jdbc.update(
        "UPDATE usuario SET nombre_completo=?,id_rol=(SELECT id_rol FROM rol WHERE"
            + " nombre=?),estado=?,password_hash=COALESCE(?,password_hash) WHERE id_usuario=?",
        fullName,
        role,
        active,
        hash,
        id);
  }

  public void profile(long id, String role) {
    if ("ADMIN".equals(role))
      jdbc.update(
          "INSERT INTO administrador(id_usuario,nivel_acceso) VALUES (?,'TOTAL') ON CONFLICT DO"
              + " NOTHING",
          id);
    else
      jdbc.update(
          "INSERT INTO cajero(id_usuario,codigo_cajero) VALUES (?,?) ON CONFLICT DO NOTHING",
          id,
          "CJ-" + id);
  }

  public List<Map<String, Object>> suppliers(String q) {
    return jdbc.queryForList(
        "SELECT * FROM proveedor WHERE nombre ILIKE ? OR documento ILIKE ? ORDER BY nombre",
        "%" + q + "%",
        "%" + q + "%");
  }

  public long supplier(String name, String type, String document) {
    return jdbc.queryForObject(
        "INSERT INTO proveedor(nombre,tipo_documento,documento) VALUES (?,?,?) RETURNING"
            + " id_proveedor",
        Long.class,
        name,
        type,
        document);
  }

  public boolean supplierNameExists(String name) {
    return Boolean.TRUE.equals(
        jdbc.queryForObject(
            "SELECT EXISTS(SELECT 1 FROM proveedor WHERE lower(nombre)=lower(?))",
            Boolean.class,
            name));
  }

  public void lockSupplierName(String name) {
    jdbc.queryForList("SELECT pg_advisory_xact_lock(hashtext(lower(?)))", name);
  }

  public void supplierState(long id, boolean active) {
    jdbc.update("UPDATE proveedor SET estado=? WHERE id_proveedor=?", active, id);
  }

  public void audit(String table, long id, String action, long actor, String detail) {
    jdbc.update(
        "INSERT INTO auditoria_cambio(tabla_afectada,id_registro,accion,id_usuario,detalle) VALUES"
            + " (?,?,?,?,?)",
        table,
        id,
        action,
        actor,
        detail);
  }

  public List<Map<String, Object>> stockSettings() {
    return jdbc.queryForList(
        "SELECT p.id_producto,p.nombre,c.nombre AS categoria,i.stock_minimo AS"
            + " individual,c.stock_minimo AS categoria_minimo,s.stock_minimo,s.stock_actual FROM"
            + " producto p JOIN categoria c USING(id_categoria) JOIN inventario i"
            + " USING(id_producto) JOIN v_stock s USING(id_producto) ORDER BY p.nombre");
  }

  public void stock(long id, Integer minimum, boolean category) {
    int changed =
        category
            ? jdbc.update("UPDATE categoria SET stock_minimo=? WHERE id_categoria=?", minimum, id)
            : jdbc.update("UPDATE inventario SET stock_minimo=? WHERE id_producto=?", minimum, id);
    if (changed != 1) throw new IllegalArgumentException("Registro inexistente");
  }
}
