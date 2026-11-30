package pe.utp.rinconcito.service;

import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.utp.rinconcito.dao.jdbc.PurchaseDao;
import pe.utp.rinconcito.domain.SaleLine;

@Service
public class SaleSubmissionService {
  private final PurchaseDao dao;
  private final SalesService sales;

  public SaleSubmissionService(PurchaseDao dao, SalesService sales) {
    this.dao = dao;
    this.sales = sales;
  }

  @Transactional
  public long confirm(List<SaleLine> lines, String method, String login, UUID token) {
    dao.lockRequest(token);
    Long existing = dao.existingSale(token);
    if (existing != null) return existing;
    long id = sales.confirm(lines, method, login);
    dao.saleRequest(id, token);
    return id;
  }
}
