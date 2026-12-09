package com.tech.source.repository;

import com.tech.source.model.Company;
import com.tech.source.model.InvStockTransfer;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface InvStockTransferRepository extends JpaRepository<InvStockTransfer, Long> {
    List<InvStockTransfer> findByCompanyOrderByCreatedAtDesc(Company company);
    Optional<InvStockTransfer> findByIdAndCompany(Long id, Company company);
    Optional<InvStockTransfer> findByCompanyAndIdempotencyKey(Company company, String idempotencyKey);
}
