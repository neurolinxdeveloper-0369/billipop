package com.tech.source.repository;

import com.tech.source.model.Company;
import com.tech.source.model.InvPoHistory;
import com.tech.source.model.InvPurchaseOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface InvPoHistoryRepository extends JpaRepository<InvPoHistory, Long> {
    List<InvPoHistory> findByCompanyAndPurchaseOrderOrderByCreatedAtDesc(Company company, InvPurchaseOrder purchaseOrder);
}
