package pe.utp.rinconcito.config;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

@EnabledIfEnvironmentVariable(
    named = "RINCONCITO_TEST_DB_URL",
    matches =
        "jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost):[0-9]+/rinconcito_test_[a-zA-Z0-9_]+")
class DatabaseMigrationIntegrationTest {
  DriverManagerDataSource source;
  JdbcTemplate jdbc;
  String schema;

  @BeforeEach
  void createSchema() {
    schema = "rinconcito_test_migration_" + UUID.randomUUID().toString().replace("-", "");
    source =
        new DriverManagerDataSource(
            System.getenv("RINCONCITO_TEST_DB_URL"),
            System.getenv().getOrDefault("RINCONCITO_TEST_DB_USER", "rinconcito_test"),
            System.getenv().getOrDefault("RINCONCITO_TEST_DB_PASSWORD", ""));
    jdbc = new JdbcTemplate(source);
    jdbc.execute("CREATE SCHEMA " + schema);
    Properties props = new Properties();
    props.setProperty("currentSchema", schema);
    source.setConnectionProperties(props);
  }

  @AfterEach
  void cleanup() {
    jdbc.execute("DROP SCHEMA " + schema + " CASCADE");
  }

  void run() throws Exception {
    new DatabaseMigration(source).migrate();
  }

  void base() {
    new ResourceDatabasePopulator(new ClassPathResource("db/schema.sql")).execute(source);
  }

  void seed() {
    jdbc.execute(
        "INSERT INTO rol(nombre) VALUES ('ADMIN'); INSERT INTO"
            + " usuario(nombre_usuario,password_hash,id_rol) VALUES"
            + " ('historico','hash-sintetico',1); INSERT INTO categoria(nombre) VALUES ('Bebidas');"
            + " INSERT INTO producto(nombre,precio,id_categoria) VALUES ('Producto"
            + " histórico',3.50,1); INSERT INTO inventario(id_producto,stock_minimo) VALUES (1,0);"
            + " INSERT INTO proveedor(nombre) VALUES ('Proveedor histórico'); INSERT INTO"
            + " ingreso_mercaderia(guia,id_proveedor,id_usuario,estado) VALUES"
            + " ('RIN-000000000045',1,1,'INGRESADO'); INSERT INTO"
            + " detalle_ingreso(id_ingreso,id_producto,cantidad,costo) VALUES (1,1,10,1.25); INSERT"
            + " INTO movimiento_inventario(tipo,cantidad,id_producto,id_usuario,id_ingreso) VALUES"
            + " ('ENTRADA',10,1,1,1); INSERT INTO venta(tipo_pago,id_usuario,fecha_pago) VALUES"
            + " ('EFECTIVO',1,now()); INSERT INTO"
            + " detalle_venta(id_venta,id_producto,cantidad,precio) VALUES (1,1,2,3.50); INSERT"
            + " INTO movimiento_inventario(tipo,cantidad,id_producto,id_usuario,id_venta) VALUES"
            + " ('SALIDA',2,1,1,1)");
  }

  @Test
  void newDatabaseAndRepeatedStartup() throws Exception {
    run();
    run();
    assertEquals(4, jdbc.queryForObject("SELECT count(*) FROM schema_migration", Integer.class));
    assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM pedido", Integer.class));
    assertNotNull(
        jdbc.queryForObject("SELECT to_regclass('auditoria_cambio')::text", String.class));
  }

  @Test
  void upgradesFourteenTablesWithoutLosingTransactions() throws Exception {
    base();
    jdbc.execute("DROP TABLE auditoria_cambio");
    seed();
    run();
    run();
    assertEquals(8L, jdbc.queryForObject("SELECT stock_actual FROM v_stock", Long.class));
    assertEquals(0, jdbc.queryForObject("SELECT stock_minimo FROM v_stock", Integer.class));
    assertEquals(
        "historico", jdbc.queryForObject("SELECT nombre_usuario FROM usuario", String.class));
    assertEquals(
        "7.00", jdbc.queryForObject("SELECT total::text FROM v_venta_total", String.class));
    assertEquals(46L, jdbc.queryForObject("SELECT nextval('guia_interna_seq')", Long.class));
  }

  @Test
  void adoptsPreviouslyAppliedManualMigration() throws Exception {
    base();
    seed();
    new ResourceDatabasePopulator(new ClassPathResource("db/migracion_mejoras_final.sql"))
        .execute(source);
    jdbc.update("UPDATE usuario SET nombre_completo='Nombre conservado'");
    run();
    run();
    assertEquals(
        "Nombre conservado",
        jdbc.queryForObject("SELECT nombre_completo FROM usuario", String.class));
    assertEquals(8L, jdbc.queryForObject("SELECT stock_actual FROM v_stock", Long.class));
  }

  @Test
  void failedMigrationRollsBackAllChanges() {
    base();
    seed();
    jdbc.execute("ALTER TABLE detalle_venta RENAME COLUMN cantidad TO cantidad_incompatible");
    assertThrows(Exception.class, this::run);
    assertNull(jdbc.queryForObject("SELECT to_regclass('schema_migration')::text", String.class));
    assertEquals(
        0,
        jdbc.queryForObject(
            "SELECT count(*) FROM information_schema.columns WHERE table_schema=current_schema()"
                + " AND table_name='usuario' AND column_name='nombre_completo'",
            Integer.class));
    assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM venta", Integer.class));
  }

  @Test
  void concurrentStartupAndChecksumProtection() throws Exception {
    try (var executor = Executors.newFixedThreadPool(2)) {
      var a =
          executor.submit(
              () -> {
                run();
                return true;
              });
      var b =
          executor.submit(
              () -> {
                run();
                return true;
              });
      assertTrue(a.get(20, TimeUnit.SECONDS));
      assertTrue(b.get(20, TimeUnit.SECONDS));
    }
    jdbc.update("UPDATE schema_migration SET checksum='alterado' WHERE version=3");
    assertThrows(IllegalStateException.class, this::run);
    assertEquals(4, jdbc.queryForObject("SELECT count(*) FROM schema_migration", Integer.class));
  }
}
