package pe.utp.rinconcito.service;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import pe.utp.rinconcito.domain.OrderLine;

class PurchaseRulesTest {
  @Test
  void fiveUnitsAtOneFiftyAreSevenFifty() {
    assertEquals(
        new BigDecimal("7.50"),
        PurchaseService.total(List.of(new OrderLine(1, 5, new BigDecimal("1.50")))));
  }

  @Test
  void invalidAndRepeatedLinesAreRejected() {
    assertThrows(
        IllegalArgumentException.class,
        () -> PurchaseService.total(List.of(new OrderLine(1, -1, BigDecimal.ONE))));
    assertThrows(
        IllegalArgumentException.class,
        () -> PurchaseService.total(List.of(new OrderLine(1, 1, new BigDecimal("1.005")))));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            PurchaseService.total(
                List.of(new OrderLine(1, 1, BigDecimal.ONE), new OrderLine(1, 1, BigDecimal.ONE))));
  }
}
