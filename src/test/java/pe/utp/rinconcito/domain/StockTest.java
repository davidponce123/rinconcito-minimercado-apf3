package pe.utp.rinconcito.domain;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class StockTest {
  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.CsvSource({
    "3,false,Normal",
    "2,true,Stock bajo",
    "1,true,Stock bajo",
    "0,true,Agotado"
  })
  void requiredThresholdBoundaries(long quantity, boolean alert, String status) {
    var stock = new Stock(1, "Producto", quantity, 2);
    org.junit.jupiter.api.Assertions.assertEquals(alert, stock.needsReorder());
    org.junit.jupiter.api.Assertions.assertEquals(status, stock.status());
  }

  @Test
  void alertaCuandoStockEsMenorAlMinimo() {
    Stock stock = new Stock(1L, "Arroz", 3, 5);

    assertTrue(stock.needsReorder());
  }

  @Test
  void alertaCuandoStockEsIgualAlMinimo() {
    Stock stock = new Stock(2L, "Azucar", 5, 5);

    assertTrue(stock.needsReorder());
  }

  @Test
  void noAlertaCuandoStockEsMayorAlMinimo() {
    Stock stock = new Stock(3L, "Leche", 10, 5);

    assertFalse(stock.needsReorder());
  }
}
