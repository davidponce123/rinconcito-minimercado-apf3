package pe.utp.rinconcito.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import pe.utp.rinconcito.domain.OrderLine;
import pe.utp.rinconcito.security.*;
import pe.utp.rinconcito.service.*;

/** Contexto completo, SQL real y plantillas Thymeleaf; jamás usa DB_URL de la aplicación. */
@EnabledIfEnvironmentVariable(
    named = "RINCONCITO_TEST_DB_URL",
    matches =
        "jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost):[0-9]+/rinconcito_test_[a-zA-Z0-9_]+")
@SpringBootTest(properties = {"spring.config.import=", "app.bootstrap.enabled=false"})
@AutoConfigureMockMvc
class ApplicationFlowIntegrationTest {
  @Test
  void salesOpensSingleProductFieldWithHistoryBelowForBothRoles() throws Exception {
    for (String role : List.of("admin", "caja")) {
      var session = login(role);
      for (String path : List.of("/sales", "/sales/new")) {
        var result =
            mvc.perform(get(path).session(session))
                .andExpect(status().isOk())
                .andExpect(view().name("sale-form"))
                .andReturn();
        String html =
            result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(html.contains("role=\"combobox\""));
        assertTrue(html.contains("data-search-url=\"/api/products/search\""));
        assertFalse(html.contains("Producto disponible"));
        assertFalse(html.contains("<select name=\"productId\""));
        assertTrue(html.indexOf("Historial reciente") > html.indexOf("Confirmar venta"));
      }
    }
  }

  @Test
  void legacyReceiptGetsAutomaticGuideAndCannotBeConfirmedTwice() throws Exception {
    var session = login("admin");
    String token = UUID.randomUUID().toString();
    for (int i = 0; i < 2; i++)
      mvc.perform(
              post("/receipts")
                  .session(session)
                  .param("_csrf", SessionFilter.token(session))
                  .param("requestId", token)
                  .param("supplierId", "1")
                  .param("productId", "1")
                  .param("quantity", "2")
                  .param("cost", "1.50")
                  .param("expiry", ""))
          .andExpect(redirectedUrl("/receipts"));
    assertEquals(
        2L,
        jdbc.queryForObject("SELECT stock_actual FROM v_stock WHERE id_producto=1", Long.class));
    assertTrue(
        jdbc.queryForObject("SELECT guia FROM ingreso_mercaderia", String.class)
            .startsWith("RIN-"));
  }

  static final String SCHEMA = "rinconcito_test_" + UUID.randomUUID().toString().replace("-", "");
  static DriverManagerDataSource source;

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) {
    source =
        new DriverManagerDataSource(
            System.getenv("RINCONCITO_TEST_DB_URL"),
            System.getenv().getOrDefault("RINCONCITO_TEST_DB_USER", "rinconcito_test"),
            System.getenv().getOrDefault("RINCONCITO_TEST_DB_PASSWORD", ""));
    new JdbcTemplate(source).execute("CREATE SCHEMA " + SCHEMA);
    var props = new Properties();
    props.setProperty("currentSchema", SCHEMA);
    source.setConnectionProperties(props);
    // El contexto debe crear y migrar una base vacía por sí mismo, igual que spring-boot:run.
    registry.add(
        "spring.datasource.url",
        () -> System.getenv("RINCONCITO_TEST_DB_URL") + "?currentSchema=" + SCHEMA);
    registry.add(
        "spring.datasource.username",
        () -> System.getenv().getOrDefault("RINCONCITO_TEST_DB_USER", "rinconcito_test"));
    registry.add(
        "spring.datasource.password",
        () -> System.getenv().getOrDefault("RINCONCITO_TEST_DB_PASSWORD", ""));
  }

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordHasher hasher;
  @Autowired PurchaseService purchases;
  @Autowired ProductRemovalService removals;
  @Autowired pe.utp.rinconcito.dao.jdbc.SearchDao searches;
  @Autowired pe.utp.rinconcito.dao.ProductDao products;
  @Autowired ReportService reports;

  @Test
  void thousandsOfProductsAndSalesStayPagedAndFiltered() throws Exception {
    jdbc.execute(
        "INSERT INTO categoria(nombre) VALUES ('Lácteos'); INSERT INTO"
            + " producto(nombre,precio,id_categoria) SELECT 'Leche prueba '||n,3.50,2 FROM"
            + " generate_series(1,5000) n; INSERT INTO inventario(id_producto) SELECT id_producto"
            + " FROM producto WHERE id_producto>1");
    jdbc.execute(
        "INSERT INTO venta(fecha,fecha_pago,tipo_pago,id_usuario) SELECT"
            + " '2026-05-02'::timestamptz,'2026-05-02'::timestamptz,'EFECTIVO',CASE WHEN n%2=0 THEN"
            + " 1 ELSE 2 END FROM generate_series(1,5000) n; INSERT INTO"
            + " detalle_venta(id_venta,id_producto,cantidad,precio) SELECT id_venta,2,1,3.50 FROM"
            + " venta");
    jdbc.execute(
        "UPDATE producto SET estado=false WHERE id_producto=3; INSERT INTO"
            + " ajuste_inventario(id_producto,cantidad,id_usuario,motivo,id_venta) SELECT"
            + " id_producto,10,1,'Datos sintéticos',1 FROM producto WHERE id_producto>1 AND"
            + " id_producto<>5001");
    assertEquals(20, searches.available("lec").size());
    assertTrue(searches.available("l").isEmpty());
    assertTrue(
        searches.available("Leche prueba 2").stream()
            .noneMatch(r -> ((Number) r.get("id")).longValue() == 3));
    assertTrue(
        searches.available("Leche prueba 5000").stream()
            .anyMatch(
                r ->
                    ((Number) r.get("id")).longValue() == 5001
                        && ((Number) r.get("stock")).longValue() == 0));
    assertTrue(searches.available("%_' OR 1=1 --").isEmpty());
    assertEquals(5000, products.countMatching("leche", 2));
    assertEquals(0, products.countMatching("leche", 1));
    assertEquals(25, products.page("leche", 2, 25, 25).size());
    var day = java.time.LocalDate.of(2026, 5, 2);
    var first = searches.sales("admin", true, "leche", 2, day, day, 0);
    var second = searches.sales("admin", true, "leche", 2, day, day, 1);
    assertEquals(25, first.items().size());
    assertTrue(first.more());
    assertNotEquals(
        first.items().getFirst().get("id_venta"), second.items().getFirst().get("id_venta"));
    assertFalse(searches.sales("admin", true, "leche", 1, day, day, 0).more());
    assertTrue(
        searches
            .sales("admin", true, "leche", 2, day.plusDays(1), day.plusDays(1), 0)
            .items()
            .isEmpty());
    assertTrue(
        searches.sales("caja", false, "leche", 2, day, day, 0).items().stream()
            .allMatch(r -> ((Number) r.get("id_venta")).longValue() % 2 == 1));
    assertEquals(5000, reports.read("sales", day, day, "leche", 2).rows().size());
    assertEquals(new BigDecimal("17500.00"), reports.read("sales", day, day, "leche", 2).total());
    var admin = login("admin");
    mvc.perform(
            get("/sales")
                .session(admin)
                .param("q", "leche")
                .param("category", "2")
                .param("from", "2026-05-02")
                .param("to", "2026-05-02"))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Anular venta")))
        .andExpect(model().attribute("items", org.hamcrest.Matchers.hasSize(25)));
    mvc.perform(get("/api/products/search").session(login("caja")).param("q", "l"))
        .andExpect(status().isOk())
        .andExpect(content().json("[]"));
    mvc.perform(get("/api/products/search").session(login("caja")).param("q", "lec"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(20));
    mvc.perform(get("/api/products/search").param("q", "lec")).andExpect(redirectedUrl("/login"));
  }

  @Test
  void reportsRejectOversizedResultsInsteadOfTruncatingOrAllocatingWithoutLimit() {
    jdbc.execute(
        "INSERT INTO producto(nombre,precio,id_categoria) SELECT 'Masivo '||n,1,1 FROM"
            + " generate_series(1,10001) n; INSERT INTO inventario(id_producto) SELECT id_producto"
            + " FROM producto WHERE id_producto>1");
    assertThrows(IllegalArgumentException.class, () -> reports.read("inventory", null, null));
    assertEquals(1, reports.read("inventory", null, null, "Masivo 10001", 1).rows().size());
  }

  @Test
  void administratorCanRemoveUnusedProductWithAuditAndCsrf() throws Exception {
    var session = login("admin");
    mvc.perform(post("/products/1/delete").session(session)).andExpect(status().isForbidden());
    mvc.perform(
            post("/products/1/delete")
                .session(session)
                .param("_csrf", SessionFilter.token(session)))
        .andExpect(redirectedUrl("/products"));
    assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM producto", Integer.class));
    assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM inventario", Integer.class));
    assertEquals(
        1,
        jdbc.queryForObject(
            "SELECT count(*) FROM auditoria_cambio WHERE tabla_afectada='producto' AND"
                + " id_registro=1 AND id_usuario=1",
            Integer.class));
  }

  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.ValueSource(
      strings = {"venta", "pedido", "recepcion", "movimiento", "ajuste", "rotacion"})
  void removalPreservesEveryKindOfProductHistory(String kind) throws Exception {
    switch (kind) {
      case "venta" ->
          jdbc.execute(
              "INSERT INTO venta(tipo_pago,id_usuario) VALUES ('EFECTIVO',1); INSERT INTO"
                  + " detalle_venta(id_venta,id_producto,cantidad,precio) VALUES (1,1,1,4.50)");
      case "pedido" ->
          purchases.create(
              1,
              List.of(new OrderLine(1, 2, new BigDecimal("1.50"))),
              "",
              UUID.randomUUID(),
              "admin");
      case "recepcion" ->
          jdbc.execute(
              "INSERT INTO ingreso_mercaderia(guia,id_proveedor,id_usuario) VALUES"
                  + " ('HISTORIA',1,1); INSERT INTO"
                  + " detalle_ingreso(id_ingreso,id_producto,cantidad,costo) VALUES (1,1,2,1.50)");
      case "movimiento" ->
          jdbc.execute(
              "INSERT INTO ingreso_mercaderia(guia,id_proveedor,id_usuario,estado) VALUES"
                  + " ('HISTORIA',1,1,'INGRESADO'); INSERT INTO"
                  + " movimiento_inventario(tipo,cantidad,id_producto,id_usuario,id_ingreso) VALUES"
                  + " ('ENTRADA',2,1,1,1)");
      case "ajuste" ->
          jdbc.execute(
              "INSERT INTO venta(tipo_pago,id_usuario) VALUES ('EFECTIVO',1); INSERT INTO"
                  + " ajuste_inventario(id_producto,cantidad,id_usuario,id_venta,motivo) VALUES"
                  + " (1,2,1,1,'historia')");
      default ->
          jdbc.execute(
              "INSERT INTO accion_baja_rotacion(id_producto,decision,id_usuario) VALUES"
                  + " (1,'Revisar',1)");
    }
    long stock =
        jdbc.queryForObject("SELECT stock_actual FROM v_stock WHERE id_producto=1", Long.class);
    var session = login("admin");
    mvc.perform(
            post("/products/1/delete")
                .session(session)
                .param("_csrf", SessionFilter.token(session)))
        .andExpect(redirectedUrl("/products"))
        .andExpect(
            flash().attribute("success", org.hamcrest.Matchers.containsString("desactivado")));
    assertFalse(
        jdbc.queryForObject("SELECT estado FROM producto WHERE id_producto=1", Boolean.class));
    assertEquals(
        stock,
        jdbc.queryForObject("SELECT stock_actual FROM v_stock WHERE id_producto=1", Long.class));
    assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM inventario", Integer.class));
  }

  @Test
  void cashierCannotDeleteOrCancelEvenWithValidCsrf() throws Exception {
    var session = login("caja");
    for (String path :
        List.of(
            "/products/1/delete", "/products/1/disable", "/sales/1/update", "/receipts/1/update")) {
      mvc.perform(
              post(path)
                  .session(session)
                  .param("_csrf", SessionFilter.token(session))
                  .param("cancel", "true")
                  .param("reason", "intento cajero")
                  .param("productId", "1")
                  .param("quantity", "1"))
          .andExpect(status().isForbidden());
    }
    mvc.perform(get("/sales").session(session))
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("Editar / anular"))));
    assertThrows(
        org.springframework.web.server.ResponseStatusException.class,
        () -> removals.remove(1, "caja"));
    assertTrue(
        jdbc.queryForObject("SELECT estado FROM producto WHERE id_producto=1", Boolean.class));
  }

  @Test
  void cancellationThroughHttpRestoresStockOnceAndKeepsDocuments() throws Exception {
    jdbc.execute(
        "INSERT INTO ingreso_mercaderia(guia,id_proveedor,id_usuario,estado) VALUES"
            + " ('CANCELAR',1,1,'INGRESADO'); INSERT INTO"
            + " detalle_ingreso(id_ingreso,id_producto,cantidad,costo) VALUES (1,1,10,1.50); INSERT"
            + " INTO movimiento_inventario(tipo,cantidad,id_producto,id_usuario,id_ingreso) VALUES"
            + " ('ENTRADA',10,1,1,1); INSERT INTO venta(tipo_pago,id_usuario,fecha_pago) VALUES"
            + " ('EFECTIVO',1,now()); INSERT INTO"
            + " detalle_venta(id_venta,id_producto,cantidad,precio) VALUES (1,1,3,4.50); INSERT"
            + " INTO movimiento_inventario(tipo,cantidad,id_producto,id_usuario,id_venta) VALUES"
            + " ('SALIDA',3,1,1,1)");
    var session = login("admin");
    String token = SessionFilter.token(session);
    // Retirar una entrada ya consumida se rechaza y revierte sin ajustes parciales.
    mvc.perform(
            post("/receipts/1/update")
                .session(session)
                .param("_csrf", token)
                .param("cancel", "true")
                .param("reason", "Retirar ingreso"))
        .andExpect(status().isBadRequest());
    assertEquals(7L, jdbc.queryForObject("SELECT stock_actual FROM v_stock", Long.class));
    for (int i = 0; i < 2; i++)
      mvc.perform(
              post("/sales/1/update")
                  .session(session)
                  .param("_csrf", token)
                  .param("cancel", "true")
                  .param("reason", "Anular venta")
                  .param("productId", "1")
                  .param("quantity", "3"))
          .andExpect(redirectedUrl("/sales/1/edit"));
    assertEquals(10L, jdbc.queryForObject("SELECT stock_actual FROM v_stock", Long.class));
    for (int i = 0; i < 2; i++)
      mvc.perform(
              post("/receipts/1/update")
                  .session(session)
                  .param("_csrf", token)
                  .param("cancel", "true")
                  .param("reason", "Anular ingreso"))
          .andExpect(redirectedUrl("/receipts/1/edit"));
    assertEquals(0L, jdbc.queryForObject("SELECT stock_actual FROM v_stock", Long.class));
    assertEquals("ANULADA", jdbc.queryForObject("SELECT estado FROM venta", String.class));
    assertEquals(
        "ANULADO", jdbc.queryForObject("SELECT estado FROM ingreso_mercaderia", String.class));
    assertEquals(
        2, jdbc.queryForObject("SELECT count(*) FROM movimiento_inventario", Integer.class));
    assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM ajuste_inventario", Integer.class));
    assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM auditoria_cambio", Integer.class));
  }

  @BeforeEach
  void seed() {
    jdbc.execute("TRUNCATE rol,categoria,proveedor RESTART IDENTITY CASCADE");
    jdbc.update("INSERT INTO rol(nombre) VALUES ('ADMIN'),('CAJERO')");
    jdbc.update(
        "INSERT INTO usuario(nombre_usuario,nombre_completo,password_hash,id_rol) VALUES"
            + " ('admin','Administrador',?,1),('caja','Cajero',?,2)",
        hasher.encode("ClaveSintetica123"),
        hasher.encode("ClaveSintetica123"));
    jdbc.update("INSERT INTO categoria(nombre) VALUES ('Bebidas')");
    jdbc.update(
        "INSERT INTO producto(nombre,precio,id_categoria) VALUES ('<script>dato</script>',4.50,1)");
    jdbc.update("INSERT INTO inventario(id_producto,stock_minimo) VALUES (1,NULL)");
    jdbc.update("INSERT INTO proveedor(nombre) VALUES ('Proveedor sintético')");
  }

  MockHttpSession login(String username) throws Exception {
    var initial = mvc.perform(get("/login")).andExpect(status().isOk()).andReturn();
    var session = (MockHttpSession) initial.getRequest().getSession();
    var result =
        mvc.perform(
                post("/login")
                    .session(session)
                    .param("_csrf", SessionFilter.token(session))
                    .param("username", username)
                    .param("password", "ClaveSintetica123"))
            .andExpect(redirectedUrl("/dashboard"))
            .andReturn();
    return (MockHttpSession) result.getRequest().getSession();
  }

  @Test
  void administratorCanRenderEveryModuleAndReceiveOrder() throws Exception {
    var session = login("admin");
    for (String path :
        List.of(
            "/dashboard",
            "/products",
            "/products/stock",
            "/suppliers",
            "/users",
            "/orders",
            "/orders/new",
            "/sales",
            "/sales/new",
            "/receipts",
            "/receipts/new",
            "/inventory",
            "/reports",
            "/reports?type=sales",
            "/reports?type=orders",
            "/reports?type=receipts",
            "/slow-moving")) mvc.perform(get(path).session(session)).andExpect(status().isOk());
    long id =
        purchases.create(
            1,
            List.of(new OrderLine(1, 13, new BigDecimal("1.50"))),
            "",
            UUID.randomUUID(),
            "admin");
    mvc.perform(get("/orders/" + id).session(session))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(org.hamcrest.Matchers.containsString("&lt;script&gt;dato&lt;/script&gt;")));
    mvc.perform(
            post("/orders/" + id + "/receive")
                .session(session)
                .param("_csrf", SessionFilter.token(session))
                .param("requestId", UUID.randomUUID().toString())
                .param("productId", "1")
                .param("quantity", "5")
                .param("expiry", "")
                .param("close", "true"))
        .andExpect(redirectedUrl("/orders/" + id));
    mvc.perform(get("/receipts/1/edit").session(session)).andExpect(status().isOk());
    mvc.perform(
            post("/sales")
                .session(session)
                .param("_csrf", SessionFilter.token(session))
                .param("requestId", UUID.randomUUID().toString())
                .param("productId", "1")
                .param("quantity", "2")
                .param("payment", "EFECTIVO"))
        .andExpect(redirectedUrl("/sales"));
    mvc.perform(get("/sales/1/edit").session(session)).andExpect(status().isOk());
    assertEquals(
        3L,
        jdbc.queryForObject("SELECT stock_actual FROM v_stock WHERE id_producto=1", Long.class));
  }

  @Test
  void cashierIsRestrictedAndDisabledSessionRevokesAccess() throws Exception {
    var session = login("caja");
    for (String path :
        List.of(
            "/users",
            "/orders",
            "/reports",
            "/sales/1/edit",
            "/products/stock",
            "/actuator/metrics"))
      mvc.perform(get(path).session(session)).andExpect(status().isForbidden());
    mvc.perform(post("/sales").session(session)).andExpect(status().isForbidden());
    jdbc.update("UPDATE usuario SET estado=false WHERE nombre_usuario='caja'");
    mvc.perform(get("/dashboard").session(session)).andExpect(redirectedUrl("/login?expired"));
  }

  @Test
  void dashboardExcludesCancelledSalesAndPreviewRendersActualCells() throws Exception {
    jdbc.update(
        "INSERT INTO venta(tipo_pago,id_usuario,fecha_pago,estado) VALUES"
            + " ('EFECTIVO',1,now(),'ANULADA'),('YAPE',1,now(),'VIGENTE')");
    jdbc.update(
        "INSERT INTO detalle_venta(id_venta,id_producto,cantidad,precio) VALUES"
            + " (1,1,3,4.50),(2,1,2,4.50)");
    var session = login("admin");
    mvc.perform(get("/dashboard").session(session)).andExpect(model().attribute("sales", 1));
    mvc.perform(get("/reports").param("type", "sales").session(session))
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("<td>EFECTIVO</td>"))))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("<td>YAPE</td>")))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("<td>9.00</td>")));
    mvc.perform(get("/reports").param("type", "inventory").session(session))
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.containsString(
                        "<td>&lt;script&gt;dato&lt;/script&gt;</td>")));
  }

  @Test
  void healthDoesNotExposeDatabaseDetailsAndFaviconIsPublic() throws Exception {
    mvc.perform(get("/actuator/health"))
        .andExpect(status().isOk())
        .andExpect(content().json("{\"status\":\"UP\"}", true));
    mvc.perform(get("/favicon.svg")).andExpect(status().isOk());
  }

  @Autowired InventoryAdjustmentService manual;

  @Test
  void inventoryAdjustmentsAreAtomicIdempotentAndAdminOnly() throws Exception {
    var token = UUID.randomUUID();
    long id = manual.adjust(1, 10, "AUMENTAR", "Diferencia de inventario", token, "admin");
    assertEquals(id, manual.adjust(1, 10, "AUMENTAR", "Diferencia de inventario", token, "admin"));
    manual.adjust(1, 7, "RECUENTO", "Recuento físico", UUID.randomUUID(), "admin");
    assertThrows(
        IllegalArgumentException.class,
        () -> manual.adjust(1, 8, "REDUCIR", "Daño", UUID.randomUUID(), "admin"));
    assertEquals(
        7L,
        jdbc.queryForObject("SELECT stock_actual FROM v_stock WHERE id_producto=1", Long.class));
    assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM ajuste_manual", Integer.class));
    var admin = login("admin");
    var caja = login("caja");
    mvc.perform(get("/inventory").session(admin)).andExpect(status().isOk());
    mvc.perform(get("/inventory").param("tab", "history").session(admin))
        .andExpect(status().isOk());
    mvc.perform(get("/inventory/1/adjust").session(admin)).andExpect(status().isOk());
    mvc.perform(get("/inventory").param("tab", "history").session(caja))
        .andExpect(status().isForbidden());
    mvc.perform(post("/inventory/1/adjust").session(caja).param("_csrf", SessionFilter.token(caja)))
        .andExpect(status().isForbidden());
    mvc.perform(
            post("/products/1/delete").session(admin).param("_csrf", SessionFilter.token(admin)))
        .andExpect(status().is3xxRedirection());
    assertEquals(
        false,
        jdbc.queryForObject("SELECT estado FROM producto WHERE id_producto=1", Boolean.class));
  }

  @Test
  void historicalInventoryUsesPeriodAndPreviewDoesNotStoreRows() throws Exception {
    manual.adjust(1, 10, "AUMENTAR", "Inventario inicial", UUID.randomUUID(), "admin");
    jdbc.update("UPDATE ajuste_manual SET fecha='2026-05-01'::timestamptz");
    manual.adjust(1, 3, "REDUCIR", "Daño", UUID.randomUUID(), "admin");
    jdbc.update("UPDATE ajuste_manual SET fecha='2026-05-15'::timestamptz WHERE id=2");
    var report =
        reports.page(
            "inventory-history",
            java.time.LocalDate.of(2026, 5, 10),
            java.time.LocalDate.of(2026, 5, 20),
            "",
            0,
            0);
    assertEquals(10L, ((Number) report.rows().getFirst().get("inicial")).longValue());
    assertEquals(7L, ((Number) report.rows().getFirst().get("final")).longValue());
    var session = login("admin");
    mvc.perform(get("/reports").session(session)).andExpect(status().isOk());
    assertTrue(session.getAttribute("reportSnapshot") instanceof ReportsPreviewController.Criteria);
  }

  @AfterAll
  static void cleanup() {
    if (source != null && SCHEMA.matches("rinconcito_test_[a-f0-9]+"))
      new JdbcTemplate(source).execute("DROP SCHEMA " + SCHEMA + " CASCADE");
  }
}
