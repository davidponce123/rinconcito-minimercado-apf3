package pe.utp.rinconcito.performance;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.*;
import pe.utp.rinconcito.domain.SaleLine;
import pe.utp.rinconcito.service.*;

/** Ensayo optativo, exclusivamente en PostgreSQL local aislado. No es un SLA de producción. */
@EnabledIfSystemProperty(named = "rinconcito.stress", matches = "true")
@EnabledIfEnvironmentVariable(
    named = "RINCONCITO_TEST_DB_URL",
    matches =
        "jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost):[0-9]+/rinconcito_test_[a-zA-Z0-9_]+")
@SpringBootTest(properties = {"spring.config.import=", "app.bootstrap.enabled=false"})
class ProductScaleIntegrationTest {
  static final String SCHEMA = "stress_" + UUID.randomUUID().toString().replace("-", "");
  static DriverManagerDataSource source;

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry r) {
    String url = System.getenv("RINCONCITO_TEST_DB_URL");
    String user = System.getenv("RINCONCITO_TEST_DB_USER");
    String password = System.getenv().getOrDefault("RINCONCITO_TEST_DB_PASSWORD", "");
    source = new DriverManagerDataSource(url, user, password);
    new JdbcTemplate(source).execute("CREATE SCHEMA " + SCHEMA);
    var props = new Properties();
    props.setProperty("currentSchema", SCHEMA);
    source.setConnectionProperties(props);
    r.add("spring.datasource.url", () -> url + "?currentSchema=" + SCHEMA);
    r.add("spring.datasource.username", () -> user);
    r.add("spring.datasource.password", () -> password);
  }

  @Autowired JdbcTemplate jdbc;
  @Autowired pe.utp.rinconcito.dao.jdbc.InventoryPanelDao panel;
  @Autowired ReportService reports;
  @Autowired ProductLookupService lookup;
  @Autowired SaleSubmissionService sales;
  final Path result = Path.of(".local", "escala-resultados.csv");

  @Test
  @Timeout(value = 15, unit = TimeUnit.MINUTES)
  void fourVolumesSearchSalesConcurrencyAndPersistence() throws Exception {
    Files.createDirectories(result.getParent());
    Files.writeString(
        result,
        "productos,operacion,muestras,mediana_ms,p95_ms,max_ms,heap_usado_mb,heap_comprometido_mb,db_mb\n");
    jdbc.execute(
        "INSERT INTO rol(nombre) VALUES ('ADMIN'); INSERT INTO"
            + " usuario(nombre_usuario,password_hash,id_rol) VALUES ('stress','no-login',1); INSERT"
            + " INTO categoria(nombre) VALUES ('Stress'); INSERT INTO proveedor(nombre) VALUES"
            + " ('Stress'); INSERT INTO ingreso_mercaderia(guia,id_proveedor,id_usuario,estado)"
            + " VALUES ('STRESS',1,1,'INGRESADO')");
    String script =
        Files.readString(Path.of("scripts/sql/GENERAR_DATOS_STRESS_1M_SOLO_PRUEBAS.sql"));
    long expectedStock = 80;
    for (int volume : new int[] {1000, 10000, 100000, 1000000}) {
      long started = System.nanoTime();
      jdbc.execute(
          "SELECT set_config('rinconcito.stress.volume','" + volume + "',false);" + script);
      assertEquals(volume, jdbc.queryForObject("SELECT count(*) FROM producto", Integer.class));
      jdbc.execute(
          "INSERT INTO movimiento_inventario(tipo,cantidad,id_producto,id_usuario,id_ingreso)"
              + " SELECT 'ENTRADA',100,id_producto,1,1 FROM producto WHERE id_producto>1 ON"
              + " CONFLICT DO NOTHING");
      jdbc.execute("ANALYZE movimiento_inventario");
      for (int page : new int[] {0, volume / 50, volume / 25 - 1}) {
        long start = System.nanoTime();
        var f =
            new pe.utp.rinconcito.dao.jdbc.InventoryPanelDao.Filter(
                "", 0, "", null, null, "id", page, null, null, "");
        assertEquals(25, panel.stock(f).rows().size());
        record(volume, "inventario_pagina_" + page, List.of(elapsed(start)));
        start = System.nanoTime();
        panel.history(f);
        record(volume, "movimientos_pagina_" + page, List.of(elapsed(start)));
      }
      long metricStart = System.nanoTime();
      assertEquals(volume, ((Number) panel.metrics().get("registrados")).intValue());
      record(volume, "indicadores", List.of(elapsed(metricStart)));
      exportAndCount(volume);
      record(volume, "carga_incremental", List.of(elapsed(started)));
      for (String term :
          List.of("le", "STRESS-0000001", "999999", "inexistente", "%_' OR 1=1 --")) {
        lookup.search(term); // calentamiento explícito, no incluido
        List<Double> times = new ArrayList<>();
        for (int n = 0; n < 7; n++) {
          started = System.nanoTime();
          var rows = lookup.search(term);
          times.add(elapsed(started));
          assertTrue(rows.size() <= 20);
        }
        record(volume, "buscar_" + term.replace(',', '_'), times);
      }
      if (volume == 1000)
        jdbc.update(
            "INSERT INTO movimiento_inventario(tipo,cantidad,id_producto,id_usuario,id_ingreso)"
                + " VALUES ('ENTRADA',80,1,1,1)");

      UUID token = UUID.randomUUID();
      started = System.nanoTime();
      long sale = sales.confirm(List.of(new SaleLine(1, 2)), "EFECTIVO", "stress", token);
      assertEquals(sale, sales.confirm(List.of(new SaleLine(1, 2)), "EFECTIVO", "stress", token));
      expectedStock -= 2;
      record(volume, "venta_y_reintento", List.of(elapsed(started)));
      List<Double> concurrent = new ArrayList<>();
      try (var executor = Executors.newFixedThreadPool(4)) {
        var gate = new CountDownLatch(1);
        List<Future<Double>> jobs = new ArrayList<>();
        for (int n = 0; n < 8; n++)
          jobs.add(
              executor.submit(
                  () -> {
                    gate.await();
                    long start = System.nanoTime();
                    lookup.search("le");
                    sales.confirm(
                        List.of(new SaleLine(1, 1)), "EFECTIVO", "stress", UUID.randomUUID());
                    return elapsed(start);
                  }));
        gate.countDown();
        for (var job : jobs) concurrent.add(job.get(60, TimeUnit.SECONDS));
      }
      expectedStock -= 8;
      record(volume, "4_clientes_8_ventas", concurrent);
      // Nueva conexión JDBC fuera del pool comprueba datos confirmados, no caché del servicio.
      var fresh = new JdbcTemplate(source);
      assertEquals(
          expectedStock,
          fresh.queryForObject("SELECT stock_actual FROM v_stock WHERE id_producto=1", Long.class));
      assertEquals(
          new java.math.BigDecimal("4.50"),
          fresh.queryForObject(
              "SELECT precio FROM detalle_venta WHERE id_venta=?",
              java.math.BigDecimal.class,
              sale));
      Files.writeString(
          Path.of(".local", "escala-plan-" + volume + ".txt"),
          String.join(
              "\n",
              jdbc.queryForList(
                  "EXPLAIN (ANALYZE,BUFFERS) SELECT id_producto,nombre,precio FROM producto WHERE"
                      + " estado=true AND nombre ILIKE '%le%' ORDER BY lower(nombre),id_producto"
                      + " LIMIT 20",
                  String.class)));
    }
    assertEquals(36, jdbc.queryForObject("SELECT count(*) FROM venta", Integer.class));
    assertEquals(
        40L,
        jdbc.queryForObject("SELECT stock_actual FROM v_stock WHERE id_producto=1", Long.class));
  }

  static double elapsed(long start) {
    return (System.nanoTime() - start) / 1_000_000d;
  }

  void record(int volume, String op, List<Double> times) throws Exception {
    times = new ArrayList<>(times);
    times.sort(Double::compareTo);
    var rt = Runtime.getRuntime();
    long size =
        jdbc.queryForObject(
            "SELECT COALESCE(sum(pg_total_relation_size(c.oid)),0)::bigint FROM pg_class c JOIN"
                + " pg_namespace n ON n.oid=c.relnamespace WHERE n.nspname=current_schema() AND"
                + " c.relkind='r'",
            Long.class);
    String line =
        String.format(
            Locale.ROOT,
            "%d,%s,%d,%.2f,%.2f,%.2f,%.1f,%.1f,%.1f%n",
            volume,
            op,
            times.size(),
            times.get(times.size() / 2),
            times.get((int) Math.ceil(times.size() * .95) - 1),
            times.getLast(),
            (rt.totalMemory() - rt.freeMemory()) / 1048576d,
            rt.totalMemory() / 1048576d,
            size / 1048576d);
    Files.writeString(result, line, StandardOpenOption.APPEND);
    System.out.print("ESCALA " + line);
  }

  void exportAndCount(int volume) throws Exception {
    var file = Files.createTempFile("rinconcito-scale-", ".xlsx");
    long start = System.nanoTime();
    try {
      var response = org.mockito.Mockito.mock(jakarta.servlet.http.HttpServletResponse.class);
      try (var output = Files.newOutputStream(file)) {
        var servlet =
            new jakarta.servlet.ServletOutputStream() {
              public boolean isReady() {
                return true;
              }

              public void setWriteListener(jakarta.servlet.WriteListener l) {}

              public void write(int b) throws java.io.IOException {
                output.write(b);
              }

              public void write(byte[] b, int off, int len) throws java.io.IOException {
                output.write(b, off, len);
              }
            };
        org.mockito.Mockito.when(response.getOutputStream()).thenReturn(servlet);
        StreamingReportExcel.write(reports, "inventory", null, null, "", 0, response);
      }
      record(volume, "excel_inventario_completo", List.of(elapsed(start)));
      try (var zip = new java.util.zip.ZipFile(file.toFile());
          var xml = zip.getInputStream(zip.getEntry("xl/worksheets/sheet1.xml"))) {
        var factory = javax.xml.stream.XMLInputFactory.newFactory();
        factory.setProperty(javax.xml.stream.XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty("javax.xml.stream.isSupportingExternalEntities", false);
        var reader = factory.createXMLStreamReader(xml);
        long count = 0;
        while (reader.hasNext()) {
          if (reader.next() == javax.xml.stream.XMLStreamConstants.START_ELEMENT
              && reader.getLocalName().equals("row")) count++;
        }
        reader.close();
        assertEquals(volume + 1, count);
      }
    } finally {
      Files.deleteIfExists(file);
    }
  }

  @AfterAll
  static void cleanup() {
    if (source != null && SCHEMA.matches("stress_[a-f0-9]+"))
      new JdbcTemplate(source).execute("DROP SCHEMA " + SCHEMA + " CASCADE");
  }
}
