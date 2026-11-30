package pe.utp.rinconcito.service;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import pe.utp.rinconcito.dao.InventoryDao;
import pe.utp.rinconcito.dao.OperationDao;
import pe.utp.rinconcito.dao.ProductDao;
import pe.utp.rinconcito.dao.jdbc.*;
import pe.utp.rinconcito.domain.ReceiptLine;
import pe.utp.rinconcito.domain.SaleLine;

/**
 * Opt-in PostgreSQL tests: a localhost test database and a fresh random schema, never application
 * data.
 */
@EnabledIfEnvironmentVariable(
    named = "RINCONCITO_TEST_DB_URL",
    matches =
        "jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost):[0-9]+/rinconcito_test_[a-zA-Z0-9_]+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class InventoryMovementsIntegrationTest {
  @Test
  void concurrentOrderReceiptsCannotOverReceive() throws Exception {
    long id = order(5);
    var service = context.getBean(PurchaseService.class);
    Supplier<Boolean> receive =
        () -> {
          try {
            service.receive(
                id, List.of(lot(1, 4, null)), "", false, false, UUID.randomUUID(), "admin");
            return true;
          } catch (IllegalArgumentException expected) {
            return false;
          }
        };
    assertEquals(1, concurrently(receive, receive).stream().filter(Boolean::booleanValue).count());
    assertEquals(4, inventory.available(1));
  }

  @Test
  void receiptQuantityEditRecalculatesFulfilmentAndRetainsLots() {
    long id = order(5);
    long receipt =
        context
            .getBean(PurchaseService.class)
            .receive(id, List.of(lot(1, 5, null)), "", true, false, UUID.randomUUID(), "admin");
    long detail =
        jdbc.queryForObject(
            "SELECT id_detalle_ingreso FROM detalle_ingreso WHERE id_ingreso=?",
            Long.class,
            receipt);
    context
        .getBean(MovementService.class)
        .receipt(receipt, List.of(detail), List.of(3), false, "corregir conteo", "admin");
    assertEquals(3, inventory.available(1));
    assertEquals("INCOMPLETO", context.getBean(PurchaseDao.class).order(id).get("estado"));
    assertEquals(1, count("detalle_ingreso"));
    assertEquals(1, count("ajuste_inventario"));
  }

  private AnnotationConfigApplicationContext context;
  private JdbcTemplate admin;
  private JdbcTemplate jdbc;
  private ReceivingService receiving;
  private SalesService sales;
  private InventoryDao inventory;
  private final String schema = "rinconcito_test_" + UUID.randomUUID().toString().replace("-", "");

  @TestConfiguration
  @EnableTransactionManagement
  @Import({
    PurchaseDao.class,
    AdminDao.class,
    MovementDao.class,
    JdbcIdentityDao.class,
    AccessService.class,
    PurchaseService.class,
    MovementService.class,
    SaleSubmissionService.class,
    AdministrationService.class,
    pe.utp.rinconcito.security.PasswordHasher.class,
    ReportDao.class,
    ReportService.class
  })
  static class Services {
    @Bean
    JdbcTemplate jdbc(DataSource source) {
      return new JdbcTemplate(source);
    }

    @Bean
    PlatformTransactionManager transactions(DataSource source) {
      return new DataSourceTransactionManager(source);
    }

    @Bean
    ProductDao products(JdbcTemplate jdbc) {
      return new JdbcProductDao(jdbc);
    }

    @Bean
    InventoryDao inventory(JdbcTemplate jdbc) {
      return new JdbcInventoryDao(jdbc);
    }

    @Bean
    OperationDao operations(JdbcTemplate jdbc) {
      return new JdbcOperationDao(jdbc);
    }

    @Bean
    ReceivingService receiving(ProductDao p, InventoryDao i, OperationDao o) {
      return new ReceivingService(p, i, o);
    }

    @Bean
    SalesService sales(ProductDao p, InventoryDao i, OperationDao o) {
      return new SalesService(p, i, o);
    }
  }

  @BeforeAll
  void connect() {
    var source = new DriverManagerDataSource();
    source.setUrl(System.getenv("RINCONCITO_TEST_DB_URL"));
    source.setUsername(System.getenv().getOrDefault("RINCONCITO_TEST_DB_USER", "rinconcito_test"));
    source.setPassword(System.getenv().getOrDefault("RINCONCITO_TEST_DB_PASSWORD", ""));
    admin = new JdbcTemplate(source);
    assertTrue(schema.matches("rinconcito_test_[a-f0-9]+"));
    admin.execute("CREATE SCHEMA " + schema);
    var properties = new Properties();
    properties.setProperty("currentSchema", schema);
    properties.setProperty("options", "-c statement_timeout=10000 -c lock_timeout=5000");
    source.setConnectionProperties(properties);
    context = new AnnotationConfigApplicationContext();
    context.registerBean(DataSource.class, () -> source);
    context.register(Services.class);
    context.refresh();
    jdbc = context.getBean(JdbcTemplate.class);
    new ResourceDatabasePopulator(new ClassPathResource("db/schema.sql")).execute(source);
    new ResourceDatabasePopulator(new ClassPathResource("db/migracion_mejoras_final.sql"))
        .execute(source);
    receiving = context.getBean(ReceivingService.class);
    sales = context.getBean(SalesService.class);
    inventory = context.getBean(InventoryDao.class);
  }

  @AfterAll
  void disconnect() {
    if (context != null) context.close();
    if (admin != null && schema.matches("rinconcito_test_[a-f0-9]+"))
      admin.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
  }

  @BeforeEach
  void seed() {
    jdbc.execute(
        "ALTER TABLE movimiento_inventario DROP CONSTRAINT IF EXISTS test_reject_movement");
    jdbc.execute("TRUNCATE rol,categoria,proveedor RESTART IDENTITY CASCADE");
    jdbc.update("INSERT INTO rol(id_rol,nombre) VALUES (1,'ADMIN')");
    jdbc.update(
        "INSERT INTO usuario(id_usuario,nombre_usuario,password_hash,id_rol) VALUES"
            + " (1,'admin','TEST_ONLY_NOT_A_LOGIN_HASH',1)");
    jdbc.update("INSERT INTO categoria(id_categoria,nombre) VALUES (1,'Prueba')");
    jdbc.update(
        "INSERT INTO proveedor(id_proveedor,nombre) VALUES (1,'Simulado A'),(2,'Simulado B')");
    jdbc.execute("SELECT setval(pg_get_serial_sequence('proveedor','id_proveedor'),2)");
    jdbc.update(
        "INSERT INTO producto(id_producto,nombre,precio,id_categoria) VALUES (1,'Prueba"
            + " A',4.50,1),(2,'Prueba B',2.00,1)");
    jdbc.update("INSERT INTO inventario(id_producto,stock_minimo) VALUES (1,5),(2,2)");
  }

  private ReceiptLine lot(long id, int quantity, LocalDate expiration) {
    return new ReceiptLine(id, quantity, new BigDecimal("2.50"), expiration);
  }

  private int count(String table) {
    return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
  }

  private long order(int quantity) {
    return context
        .getBean(PurchaseService.class)
        .create(
            1,
            List.of(new pe.utp.rinconcito.domain.OrderLine(1, quantity, new BigDecimal("1.50"))),
            "",
            UUID.randomUUID(),
            "admin");
  }

  @Test
  void orderDoesNotChangeStockAndPartialReceiptsAccumulateExactlyOnce() {
    long id = order(13);
    assertEquals(0, inventory.available(1));
    var service = context.getBean(PurchaseService.class);
    var dao = context.getBean(PurchaseDao.class);
    UUID token = UUID.randomUUID();
    long receipt =
        service.receive(id, List.of(lot(1, 5, null)), "parcial", true, false, token, "admin");
    assertEquals(
        receipt,
        service.receive(id, List.of(lot(1, 5, null)), "parcial", true, false, token, "admin"));
    assertEquals(5, inventory.available(1));
    assertEquals("INCOMPLETO", dao.order(id).get("estado"));
    assertEquals(5L, ((Number) dao.lines(id).getFirst().get("recibido")).longValue());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            service.receive(
                id, List.of(lot(1, 9, null)), "", false, true, UUID.randomUUID(), "admin"));
    service.receive(
        id, List.of(lot(1, 8, null)), "complementaria", true, true, UUID.randomUUID(), "admin");
    assertEquals(13, inventory.available(1));
    assertEquals("COMPLETO", dao.order(id).get("estado"));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            service.receive(
                id, List.of(lot(1, 1, null)), "", false, true, UUID.randomUUID(), "admin"));
  }

  @Test
  void zeroReceivedIsMissingAndCreatesNoStockMovement() {
    long id = order(13);
    context
        .getBean(PurchaseService.class)
        .receive(id, List.of(lot(1, 0, null)), "faltante", true, false, UUID.randomUUID(), "admin");
    assertEquals(0, inventory.available(1));
    assertEquals(0, count("movimiento_inventario"));
    assertEquals("INCOMPLETO", context.getBean(PurchaseDao.class).order(id).get("estado"));
  }

  @Test
  void editingAndCancellingSalesPreservesOriginalMovementsAndPrice() {
    receiving.register(1, "EDIT", List.of(lot(1, 10, null)), "admin");
    long sale = sales.confirm(List.of(new SaleLine(1, 3)), "EFECTIVO", "admin");
    jdbc.update("UPDATE producto SET precio=99 WHERE id_producto=1");
    var changes = context.getBean(MovementService.class);
    changes.sale(sale, List.of(new SaleLine(1, 5)), false, "corrección", "admin");
    assertEquals(5, inventory.available(1));
    assertEquals(
        new BigDecimal("4.50"),
        jdbc.queryForObject(
            "SELECT precio FROM detalle_venta WHERE id_venta=?", BigDecimal.class, sale));
    changes.sale(sale, List.of(), true, "anular", "admin");
    changes.sale(sale, List.of(), true, "reintento", "admin");
    assertEquals(10, inventory.available(1));
    assertEquals(2, count("movimiento_inventario"));
    assertEquals(2, count("ajuste_inventario"));
    assertEquals(4, count("auditoria_cambio"));
  }

  @Test
  void cancellingReceiptReopensFulfilmentAndCannotMakeStockNegative() {
    long id = order(5);
    long receipt =
        context
            .getBean(PurchaseService.class)
            .receive(id, List.of(lot(1, 5, null)), "", true, false, UUID.randomUUID(), "admin");
    long sale = sales.confirm(List.of(new SaleLine(1, 1)), "EFECTIVO", "admin");
    var changes = context.getBean(MovementService.class);
    assertThrows(
        IllegalArgumentException.class,
        () -> changes.receipt(receipt, List.of(), List.of(), true, "anulación", "admin"));
    assertEquals(4, inventory.available(1));
    changes.sale(sale, List.of(), true, "corrección", "admin");
    changes.receipt(receipt, List.of(), List.of(), true, "anulación", "admin");
    assertEquals(0, inventory.available(1));
    assertEquals("INCOMPLETO", context.getBean(PurchaseDao.class).order(id).get("estado"));
  }

  @Test
  void repeatedSaleSubmissionDoesNotDuplicateStock() {
    receiving.register(1, "ONCE", List.of(lot(1, 5, null)), "admin");
    var service = context.getBean(SaleSubmissionService.class);
    UUID token = UUID.randomUUID();
    long id = service.confirm(List.of(new SaleLine(1, 2)), "EFECTIVO", "admin", token);
    assertEquals(id, service.confirm(List.of(new SaleLine(1, 2)), "EFECTIVO", "admin", token));
    assertEquals(3, inventory.available(1));
    assertEquals(1, count("venta"));
  }

  @Test
  void stockMinimumUsesProductThenCategoryThenTwoAndClearsAfterRestocking() {
    var settings = context.getBean(AdministrationService.class);
    settings.stock(1, null, false, "admin");
    settings.stock(1, null, true, "admin");
    assertEquals(2, inventory.stock().getFirst().minimum());
    settings.stock(1, 4, true, "admin");
    assertEquals(4, inventory.stock().getFirst().minimum());
    settings.stock(1, 2, false, "admin");
    assertEquals(2, inventory.stock().getFirst().minimum());
    receiving.register(1, "THRESHOLD", List.of(lot(1, 2, null)), "admin");
    assertTrue(inventory.stock().getFirst().needsReorder());
    receiving.register(1, "RESTOCK", List.of(lot(1, 1, null)), "admin");
    assertFalse(inventory.stock().getFirst().needsReorder());
  }

  @Test
  void lastAdministratorCannotBeDisabledOrDemoted() {
    var service = context.getBean(AdministrationService.class);
    assertThrows(
        IllegalArgumentException.class,
        () -> service.updateUser(1, "Admin", "ADMIN", false, "", "admin"));
    assertThrows(
        IllegalArgumentException.class,
        () -> service.updateUser(1, "Admin", "CAJERO", true, "", "admin"));
    assertTrue(jdbc.queryForObject("SELECT estado FROM usuario WHERE id_usuario=1", Boolean.class));
  }

  @Test
  void duplicateSupplierRejectedAndTextIsStoredAsData() {
    var service = context.getBean(AdministrationService.class);
    service.supplier("<script>alert(1)</script>", "OTRO", "ABC-123", "admin");
    assertThrows(
        org.springframework.dao.DuplicateKeyException.class,
        () -> service.supplier("Otro nombre", "OTRO", "ABC-123", "admin"));
    assertEquals(3, count("proveedor"));
  }

  @Test
  void subcentCostCannotBeRoundedIntoARecordedLot() {
    var valid = lot(1, 4, null);
    var subcent = new ReceiptLine(1, 6, new BigDecimal("1.005"), null);
    assertThrows(
        IllegalArgumentException.class,
        () -> receiving.register(1, "G-SUBCENT", List.of(valid, subcent), "admin"));
    assertEquals(0, count("ingreso_mercaderia"));
    assertEquals(0, count("detalle_ingreso"));
    assertEquals(0, count("movimiento_inventario"));
    assertEquals(0, inventory.available(1));
  }

  @Test
  void oversizedCostIsRejectedAsAValidationError() {
    var oversized = new ReceiptLine(1, 3, new BigDecimal("100000000"), null);
    assertThrows(
        IllegalArgumentException.class,
        () -> receiving.register(1, "G-RANGE", List.of(oversized), "admin"));
    assertEquals(0, count("ingreso_mercaderia"));
    assertEquals(0, count("detalle_ingreso"));
    assertEquals(0, count("movimiento_inventario"));
    assertEquals(0, inventory.available(1));
  }

  @Test
  void exactCostsAndOptionalExpirationsSurviveConsolidation() {
    var dated = new ReceiptLine(1, 4, new BigDecimal("3.4000"), LocalDate.now().plusMonths(2));
    var undated = new ReceiptLine(1, 6, new BigDecimal("1E+1"), null);
    long id = receiving.register(1, "G-EXACT", List.of(dated, undated), "admin");
    assertEquals(
        List.of(new BigDecimal("3.40"), new BigDecimal("10.00")),
        jdbc.query(
            "SELECT costo FROM detalle_ingreso WHERE id_ingreso=? ORDER BY id_detalle_ingreso",
            (rs, n) -> rs.getBigDecimal(1),
            id));
    assertNull(
        jdbc.queryForObject(
            "SELECT fecha_vencimiento FROM detalle_ingreso WHERE id_ingreso=? ORDER BY"
                + " id_detalle_ingreso DESC LIMIT 1",
            java.sql.Date.class,
            id));
    assertEquals(2, count("detalle_ingreso"));
    assertEquals(1, count("movimiento_inventario"));
    assertEquals(10, inventory.available(1));
  }

  @Test
  void preservesLotsAndConsolidatesEntryThenSaleLeavesSeven() {
    var date = LocalDate.now().plusMonths(3);
    long receipt =
        receiving.register(
            1, " G-01 ", List.of(lot(1, 4, date), lot(1, 6, date.plusMonths(2))), "admin");
    assertEquals(2, count("detalle_ingreso"));
    assertEquals(1, count("movimiento_inventario"));
    assertEquals(10, inventory.available(1));
    assertEquals(
        List.of(date, date.plusMonths(2)),
        jdbc.query(
            "SELECT fecha_vencimiento FROM detalle_ingreso WHERE id_ingreso=? ORDER BY"
                + " id_detalle_ingreso",
            (rs, n) -> rs.getDate(1).toLocalDate(),
            receipt));
    assertEquals(
        "G-01",
        jdbc.queryForObject(
            "SELECT guia FROM ingreso_mercaderia WHERE id_ingreso=?", String.class, receipt));
    sales.confirm(List.of(new SaleLine(1, 3)), "EFECTIVO", "admin");
    assertEquals(7, inventory.available(1));
    var stock =
        inventory.stock().stream().filter(s -> s.productId() == 1).findFirst().orElseThrow();
    assertEquals(7, stock.quantity());
    assertEquals(5, stock.minimum());
    assertFalse(stock.needsReorder());
    assertEquals(2, count("movimiento_inventario"));
    assertThrows(
        IllegalArgumentException.class,
        () -> sales.confirm(List.of(new SaleLine(1, 8)), "EFECTIVO", "admin"));
    assertEquals(1, count("venta"));
    assertEquals(7, inventory.available(1));
  }

  @Test
  void duplicateGuideCannotCreateAnotherReceiptOrMovement() {
    receiving.register(1, "G-01", List.of(lot(1, 5, null)), "admin");
    assertThrows(
        DuplicateKeyException.class,
        () -> receiving.register(1, " G-01 ", List.of(lot(1, 9, null)), "admin"));
    assertEquals(1, count("ingreso_mercaderia"));
    assertEquals(1, count("detalle_ingreso"));
    assertEquals(1, count("movimiento_inventario"));
    assertEquals(5, inventory.available(1));
    receiving.register(2, "G-01", List.of(lot(1, 2, null)), "admin");
    assertEquals(7, inventory.available(1));
  }

  @Test
  void expiredLotDoesNotWriteAnything() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            receiving.register(1, "G", List.of(lot(1, 3, LocalDate.now().minusDays(1))), "admin"));
    assertEquals(0, count("ingreso_mercaderia"));
    assertEquals(0, count("detalle_ingreso"));
    assertEquals(0, count("movimiento_inventario"));
    assertEquals(0, inventory.available(1));
  }

  @Test
  void movementFailureRollsBackHeaderAllLotsAndEarlierMovement() {
    // Failure after header, both details and the first product's entry were already inserted.
    jdbc.execute(
        "ALTER TABLE movimiento_inventario ADD CONSTRAINT test_reject_movement"
            + " CHECK(cantidad<>13)");
    assertThrows(
        DataIntegrityViolationException.class,
        () -> receiving.register(1, "G", List.of(lot(1, 2, null), lot(2, 13, null)), "admin"));
    assertEquals(0, count("ingreso_mercaderia"));
    assertEquals(0, count("detalle_ingreso"));
    assertEquals(0, count("movimiento_inventario"));
    assertEquals(0, inventory.available(1));
    assertEquals(0, inventory.available(2));
  }

  private List<Boolean> concurrently(Supplier<Boolean> first, Supplier<Boolean> second)
      throws Exception {
    var start = new CountDownLatch(1);
    var executor = Executors.newFixedThreadPool(2);
    try {
      var a =
          executor.submit(
              () -> {
                start.await();
                return first.get();
              });
      var c =
          executor.submit(
              () -> {
                start.await();
                return second.get();
              });
      start.countDown();
      return List.of(a.get(15, TimeUnit.SECONDS), c.get(15, TimeUnit.SECONDS));
    } finally {
      executor.shutdownNow();
      assertTrue(executor.awaitTermination(15, TimeUnit.SECONDS));
    }
  }

  @Test
  void concurrentReceiptsKeepEveryEntry() throws Exception {
    concurrently(
        () -> {
          receiving.register(1, "G-A", List.of(lot(1, 4, null)), "admin");
          return true;
        },
        () -> {
          receiving.register(1, "G-B", List.of(lot(1, 6, null)), "admin");
          return true;
        });
    assertEquals(10, inventory.available(1));
    assertEquals(2, count("ingreso_mercaderia"));
    assertEquals(2, count("movimiento_inventario"));
  }

  @Test
  void inventoryIncludesZeroStockAndWarnsAtMinimum() {
    var initial =
        inventory.stock().stream().filter(s -> s.productId() == 1).findFirst().orElseThrow();
    assertEquals(0, initial.quantity());
    assertTrue(initial.needsReorder());
    receiving.register(1, "G-MIN", List.of(lot(1, 5, null)), "admin");
    var atMinimum =
        inventory.stock().stream().filter(s -> s.productId() == 1).findFirst().orElseThrow();
    assertEquals(5, atMinimum.quantity());
    assertTrue(atMinimum.needsReorder());
  }

  @Test
  void concurrentSameGuideRecordsOnlyOneReceipt() throws Exception {
    Supplier<Boolean> receive =
        () -> {
          try {
            receiving.register(1, "G-SAME", List.of(lot(1, 3, null)), "admin");
            return true;
          } catch (DuplicateKeyException expected) {
            return false;
          }
        };
    assertEquals(1, concurrently(receive, receive).stream().filter(Boolean::booleanValue).count());
    assertEquals(1, count("ingreso_mercaderia"));
    assertEquals(1, count("detalle_ingreso"));
    assertEquals(1, count("movimiento_inventario"));
    assertEquals(3, inventory.available(1));
  }

  @Test
  void twoCashiersCannotSellTheSameLastUnit() throws Exception {
    receiving.register(1, "G-LAST", List.of(lot(1, 1, null)), "admin");
    Supplier<Boolean> sell =
        () -> {
          try {
            sales.confirm(List.of(new SaleLine(1, 1)), "EFECTIVO", "admin");
            return true;
          } catch (IllegalArgumentException expected) {
            return false;
          }
        };
    assertEquals(1, concurrently(sell, sell).stream().filter(Boolean::booleanValue).count());
    assertEquals(0, inventory.available(1));
    assertEquals(1, count("venta"));
    assertEquals(1, count("detalle_venta"));
    assertEquals(2, count("movimiento_inventario"));
  }
}
