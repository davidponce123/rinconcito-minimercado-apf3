package pe.utp.rinconcito.domain;

import java.math.BigDecimal;

public record OrderLine(long productId, int quantity, BigDecimal price) {
  public BigDecimal subtotal() {
    return price.multiply(BigDecimal.valueOf(quantity));
  }
}
