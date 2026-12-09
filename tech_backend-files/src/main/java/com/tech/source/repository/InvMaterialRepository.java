package com.tech.source.repository;

import com.tech.source.model.Company;
import com.tech.source.model.InvMaterial;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface InvMaterialRepository extends JpaRepository<InvMaterial, Long> {
    List<InvMaterial> findByCompanyOrderByNameAsc(Company company);
    List<InvMaterial> findByCompanyAndIsActiveTrueOrderByNameAsc(Company company);
    Optional<InvMaterial> findByIdAndCompany(Long id, Company company);
}
