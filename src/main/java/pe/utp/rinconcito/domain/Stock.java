package pe.utp.rinconcito.domain;

/** Existencia derivada de los movimientos y umbral de reposición. */
public record Stock(long productId, String name, long quantity, long minimum, String category) {
  public Stock(long productId, String name, long quantity, long minimum) {
    this(productId, name, quantity, minimum, "");
  }

  public boolean needsReorder() {
    return quantity <= minimum;
  }

  public String status() {
    return quantity == 0 ? "Agotado" : needsReorder() ? "Stock bajo" : "Normal";
  }
}
