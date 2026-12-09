package com.tech.source.repository;

import com.tech.source.model.Company;
import com.tech.source.model.InvProductionBatch;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface InvProductionBatchRepository extends JpaRepository<InvProductionBatch, Long> {
    List<InvProductionBatch> findByCompanyOrderByCreatedAtDesc(Company company);
    Optional<InvProductionBatch> findByIdAndCompany(Long id, Company company);
    Optional<InvProductionBatch> findByCompanyAndIdempotencyKey(Company company, String idempotencyKey);
    List<InvProductionBatch> findByCompanyAndStatusIn(Company company, List<String> statuses);
}
