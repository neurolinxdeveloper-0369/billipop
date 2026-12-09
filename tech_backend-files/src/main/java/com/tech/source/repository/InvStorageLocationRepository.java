package com.tech.source.repository;

import com.tech.source.model.Company;
import com.tech.source.model.InvStorageLocation;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface InvStorageLocationRepository extends JpaRepository<InvStorageLocation, Long> {
    List<InvStorageLocation> findByCompanyOrderByNameAsc(Company company);
    Optional<InvStorageLocation> findByIdAndCompany(Long id, Company company);
    List<InvStorageLocation> findByCompanyAndParentLocation(Company company, InvStorageLocation parentLocation);
    Optional<InvStorageLocation> findByCompanyAndBarcodeIgnoreCaseAndIsArchivedFalse(Company company, String barcode);
}
