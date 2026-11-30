package pe.utp.rinconcito.controller;

import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.*;
import pe.utp.rinconcito.service.ProductLookupService;

@RestController
public class ProductLookupController {
  private final ProductLookupService service;

  public ProductLookupController(ProductLookupService service) {
    this.service = service;
  }

  // Alias anterior conservado para páginas abiertas antes de actualizar.
  @GetMapping({"/api/products/search", "/sales/products"})
  public List<Map<String, Object>> search(@RequestParam(defaultValue = "") String q) {
    return service.search(q);
  }
}
