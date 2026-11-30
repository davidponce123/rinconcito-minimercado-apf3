package pe.utp.rinconcito.service;

import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import pe.utp.rinconcito.dao.jdbc.SearchDao;

/** Normaliza la búsqueda interactiva sin cargar el catálogo completo. */
@Service
public class ProductLookupService {
  private final SearchDao dao;

  public ProductLookupService(SearchDao dao) {
    this.dao = dao;
  }

  public List<Map<String, Object>> search(String value) {
    String q = SearchDao.text(value);
    return q.length() < 2 ? List.of() : dao.available(q);
  }
}
