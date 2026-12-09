package com.tech.source.repository;

import com.tech.source.model.Company;
import com.tech.source.model.InvAuditLog;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface InvAuditLogRepository extends JpaRepository<InvAuditLog, Long> {
    List<InvAuditLog> findTop200ByCompanyOrderByCreatedAtDescIdDesc(Company company);
    List<InvAuditLog> findTop200ByCompanyAndModuleOrderByCreatedAtDescIdDesc(Company company, String module);
    List<InvAuditLog> findTop100ByCompanyAndModuleAndEntityIdOrderByCreatedAtDescIdDesc(Company company, String module, Long entityId);
}
