package com.tech.source.repository;

import com.tech.source.model.Company;
import com.tech.source.model.InvMaterial;
import com.tech.source.model.InvStockMovement;
import com.tech.source.model.InvStorageLocation;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface InvStockMovementRepository extends JpaRepository<InvStockMovement, Long> {
    List<InvStockMovement> findTop200ByCompanyOrderByCreatedAtDescIdDesc(Company company);
    List<InvStockMovement> findTop100ByCompanyAndLocationOrderByCreatedAtDescIdDesc(Company company, InvStorageLocation location);
    List<InvStockMovement> findTop100ByCompanyAndMaterialOrderByCreatedAtDescIdDesc(Company company, InvMaterial material);
    Optional<InvStockMovement> findByCompanyAndIdempotencyKey(Company company, String idempotencyKey);
}
