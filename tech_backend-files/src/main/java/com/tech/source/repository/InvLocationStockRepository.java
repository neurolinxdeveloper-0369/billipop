package com.tech.source.repository;

import com.tech.source.model.Company;
import com.tech.source.model.InvLocationStock;
import com.tech.source.model.InvMaterial;
import com.tech.source.model.InvStorageLocation;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import java.util.List;
import java.util.Optional;

public interface InvLocationStockRepository extends JpaRepository<InvLocationStock, Long> {
    List<InvLocationStock> findByCompany(Company company);
    List<InvLocationStock> findByCompanyAndLocation(Company company, InvStorageLocation location);
    List<InvLocationStock> findByCompanyAndMaterial(Company company, InvMaterial material);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<InvLocationStock> findByLocationAndMaterial(InvStorageLocation location, InvMaterial material);
}
