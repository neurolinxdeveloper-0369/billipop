package com.tech.source.repository;

import com.tech.source.model.Company;
import com.tech.source.model.InvProductionBatch;
import com.tech.source.model.InvProductionVariance;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface InvProductionVarianceRepository extends JpaRepository<InvProductionVariance, Long> {
    List<InvProductionVariance> findByCompanyOrderByCreatedAtDesc(Company company);
    List<InvProductionVariance> findByCompanyAndProductionBatch(Company company, InvProductionBatch productionBatch);
    Optional<InvProductionVariance> findByIdAndCompany(Long id, Company company);
}
