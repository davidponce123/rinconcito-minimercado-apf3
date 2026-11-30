package pe.utp.rinconcito.service;

import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.utp.rinconcito.dao.jdbc.PurchaseDao;
import pe.utp.rinconcito.domain.ReceiptLine;

/** Conserva la recepción sin pedido con guía automática y confirmación única. */
@Service
public class ReceiptSubmissionService {
  private final PurchaseDao dao;
  private final ReceivingService receiving;
  private final AccessService access;

  public ReceiptSubmissionService(
      PurchaseDao dao, ReceivingService receiving, AccessService access) {
    this.dao = dao;
    this.receiving = receiving;
    this.access = access;
  }

  @Transactional
  public long confirm(long supplier, List<ReceiptLine> lines, String login, UUID token) {
    access.admin(login);
    dao.lockRequest(token);
    Long previous = dao.existingReceipt(token);
    if (previous != null) return previous;
    long id = receiving.register(supplier, dao.guide(), lines, login);
    dao.receiptRequest(id, token);
    return id;
  }
}
