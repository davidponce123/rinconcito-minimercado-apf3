package pe.utp.rinconcito.config;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.util.HexFormat;
import javax.sql.DataSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Component;

/** Migraciones JDBC al crear el contexto, antes de aceptar peticiones o crear usuarios. */
@Component("databaseMigration")
public class DatabaseMigration implements InitializingBean {
  private final DataSource source;

  public DatabaseMigration(DataSource source) {
    this.source = source;
  }

  @Override
  public void afterPropertiesSet() throws Exception {
    migrate();
  }

  public void migrate() throws Exception {
    var log = LoggerFactory.getLogger(getClass());
    try (Connection connection = source.getConnection()) {
      connection.setAutoCommit(false);
      try {
        // Una sola instancia migra a la vez, también durante un arranque simultáneo en Railway.
        try (var statement = connection.createStatement()) {
          statement.execute("SELECT pg_advisory_xact_lock(741003025)");
          statement.execute(
              "CREATE TABLE IF NOT EXISTS schema_migration (version INTEGER PRIMARY KEY, script"
                  + " VARCHAR(100) NOT NULL, checksum VARCHAR(64) NOT NULL, fecha TIMESTAMPTZ NOT"
                  + " NULL DEFAULT now())");
        }
        boolean existing;
        try (var statement = connection.createStatement();
            var rows = statement.executeQuery("SELECT to_regclass('rol') IS NOT NULL")) {
          rows.next();
          existing = rows.getBoolean(1);
        }
        apply(connection, 1, "schema.sql", !existing);
        apply(connection, 2, "migracion_14_a_15.sql", true);
        apply(connection, 3, "migracion_mejoras_final.sql", true);
        apply(connection, 4, "migracion_busqueda_remota.sql", true);
        apply(connection, 5, "migracion_inventario_panel.sql", true);
        // El cuerpo de la función PL/pgSQL contiene ';': este script separa sentencias con @@.
        apply(connection, 6, "migracion_rendimiento_inventario.sql", true, "@@");
        connection.commit();
        log.info(
            "Base de datos lista: esquema versión 6; migraciones confirmadas antes de"
                + " InitialAdmin");
      } catch (Exception error) {
        connection.rollback();
        log.error(
            "Migración revertida. No se iniciará el sistema con un esquema incompleto.", error);
        throw error;
      }
    }
  }

  private void apply(Connection connection, int version, String file, boolean execute)
      throws Exception {
    apply(connection, version, file, execute, ";");
  }

  private void apply(
      Connection connection, int version, String file, boolean execute, String separator)
      throws Exception {
    var resource = new ClassPathResource("db/" + file);
    String checksum;
    try (var input = resource.getInputStream()) {
      checksum =
          HexFormat.of()
              .formatHex(MessageDigest.getInstance("SHA-256").digest(input.readAllBytes()));
    }
    try (var query =
        connection.prepareStatement("SELECT checksum FROM schema_migration WHERE version=?")) {
      query.setInt(1, version);
      try (var rows = query.executeQuery()) {
        if (rows.next()) {
          if (!checksum.equals(rows.getString(1)))
            throw new IllegalStateException(
                "El script ya aplicado cambió: "
                    + file
                    + ". Crear una nueva migración; no alterar el historial.");
          return;
        }
      }
    }
    LoggerFactory.getLogger(getClass())
        .info(
            "Migración {}: {} ({})",
            version,
            file,
            execute ? "aplicar" : "base existente conservada");
    if (execute)
      ScriptUtils.executeSqlScript(
          connection,
          new EncodedResource(resource, StandardCharsets.UTF_8),
          false,
          false,
          ScriptUtils.DEFAULT_COMMENT_PREFIX,
          separator,
          ScriptUtils.DEFAULT_BLOCK_COMMENT_START_DELIMITER,
          ScriptUtils.DEFAULT_BLOCK_COMMENT_END_DELIMITER);
    try (var insert =
        connection.prepareStatement(
            "INSERT INTO schema_migration(version,script,checksum) VALUES (?,?,?)")) {
      insert.setInt(1, version);
      insert.setString(2, file);
      insert.setString(3, checksum);
      insert.executeUpdate();
    }
  }
}
