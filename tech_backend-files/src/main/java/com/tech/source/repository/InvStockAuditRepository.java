package com.tech.source.repository;

import com.tech.source.model.Company;
import com.tech.source.model.InvStockAudit;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface InvStockAuditRepository extends JpaRepository<InvStockAudit, Long> {
    List<InvStockAudit> findByCompanyOrderByCreatedAtDesc(Company company);
}
