package com.tech.source.repository;

import com.tech.source.model.Company;
import com.tech.source.model.InvPurchaseOrder;
import com.tech.source.model.InvWhatsappLog;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface InvWhatsappLogRepository extends JpaRepository<InvWhatsappLog, Long> {
    List<InvWhatsappLog> findByCompanyOrderByCreatedAtDesc(Company company);
    List<InvWhatsappLog> findByCompanyAndPurchaseOrderOrderByCreatedAtDesc(Company company, InvPurchaseOrder purchaseOrder);
    Optional<InvWhatsappLog> findByIdAndCompany(Long id, Company company);
    Optional<InvWhatsappLog> findByProviderMessageId(String providerMessageId);
}
