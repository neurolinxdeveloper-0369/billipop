package com.tech.source.repository;

import com.tech.source.model.Company;
import com.tech.source.model.InvGoodsReceipt;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface InvGoodsReceiptRepository extends JpaRepository<InvGoodsReceipt, Long> {
    List<InvGoodsReceipt> findByCompanyOrderByReceivedAtDesc(Company company);
    Optional<InvGoodsReceipt> findByIdAndCompany(Long id, Company company);
    Optional<InvGoodsReceipt> findByCompanyAndIdempotencyKey(Company company, String idempotencyKey);
}
