package com.tech.source.repository;

import com.tech.source.model.Company;
import com.tech.source.model.InvPurchaseOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface InvPurchaseOrderRepository extends JpaRepository<InvPurchaseOrder, Long> {
    List<InvPurchaseOrder> findByCompanyOrderByCreatedAtDesc(Company company);
    Optional<InvPurchaseOrder> findByIdAndCompany(Long id, Company company);
    Optional<InvPurchaseOrder> findByCompanyAndPoNumberIgnoreCase(Company company, String poNumber);
    Optional<InvPurchaseOrder> findByCompanyAndIdempotencyKey(Company company, String idempotencyKey);
    List<InvPurchaseOrder> findByCompanyAndStatusIn(Company company, List<String> statuses);
}
