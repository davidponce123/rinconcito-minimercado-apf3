package pe.utp.rinconcito.service;

import java.util.Set;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.utp.rinconcito.dao.jdbc.AdminDao;
import pe.utp.rinconcito.security.PasswordHasher;

@Service
public class AdministrationService {
  private final AdminDao dao;
  private final AccessService access;
  private final PasswordHasher hasher;

  public AdministrationService(AdminDao dao, AccessService access, PasswordHasher hasher) {
    this.dao = dao;
    this.access = access;
    this.hasher = hasher;
  }

  @Transactional
  public long createUser(String username, String name, String password, String role, String login) {
    long actor = access.admin(login).id();
    validateNameRole(name, role);
    if (username == null || !username.matches("[\\p{L}\\p{N}_.-]{1,40}"))
      throw new IllegalArgumentException("Usuario inválido");
    long id =
        dao.createUser(username, StringUtils.normalizeSpace(name), hasher.encode(password), role);
    dao.profile(id, role);
    dao.audit("usuario", id, "INSERT", actor, "Alta de cuenta con rol " + role);
    return id;
  }

  @Transactional
  public void updateUser(
      long id, String name, String role, boolean active, String password, String login) {
    long actor = access.admin(login).id();
    validateNameRole(name, role);
    dao.lockUsers();
    var before = dao.user(id);
    if (Boolean.TRUE.equals(before.get("estado"))
        && "ADMIN".equals(before.get("rol"))
        && (!active || !"ADMIN".equals(role))
        && dao.admins() <= 1)
      throw new IllegalArgumentException("Debe quedar al menos un administrador activo");
    dao.updateUser(
        id,
        StringUtils.normalizeSpace(name),
        role,
        active,
        StringUtils.isBlank(password) ? null : hasher.encode(password));
    dao.profile(id, role);
    dao.audit("usuario", id, "UPDATE", actor, "Rol=" + role + ", activo=" + active);
  }

  private void validateNameRole(String name, String role) {
    if (StringUtils.isBlank(name)
        || name.length() > 120
        || !Set.of("ADMIN", "CAJERO").contains(role))
      throw new IllegalArgumentException("Nombre completo y rol válidos son obligatorios");
  }

  @Transactional
  public long supplier(String name, String type, String document, String login) {
    long actor = access.admin(login).id();
    name = StringUtils.normalizeSpace(name);
    if (StringUtils.isBlank(name)
        || name.length() > 80
        || type == null
        || !Set.of("RUC", "DNI", "OTRO").contains(type)
        || StringUtils.isBlank(document))
      throw new IllegalArgumentException("Completa nombre y documento");
    document = document.trim().toUpperCase(java.util.Locale.ROOT);
    if ((type.equals("RUC") && !document.matches("[0-9]{11}"))
        || (type.equals("DNI") && !document.matches("[0-9]{8}"))
        || !document.matches("[A-Z0-9-]{1,30}"))
      throw new IllegalArgumentException("Documento inválido");
    dao.lockSupplierName(name);
    if (dao.supplierNameExists(name))
      throw new IllegalArgumentException(
          "Ya existe un proveedor con ese nombre; selecciónalo en el buscador");
    long id = dao.supplier(name, type, document);
    dao.audit("proveedor", id, "INSERT", actor, "Alta de proveedor");
    return id;
  }

  @Transactional
  public void supplierState(long id, boolean active, String login) {
    long actor = access.admin(login).id();
    dao.supplierState(id, active);
    dao.audit("proveedor", id, "CAMBIO_ESTADO", actor, "Activo=" + active);
  }

  @Transactional
  public void stock(long id, Integer minimum, boolean category, String login) {
    long actor = access.admin(login).id();
    if (minimum != null && minimum < 0)
      throw new IllegalArgumentException("El mínimo debe ser un entero no negativo");
    dao.stock(id, minimum, category);
    dao.audit(
        category ? "categoria" : "inventario", id, "UPDATE", actor, "Stock mínimo=" + minimum);
  }
}
