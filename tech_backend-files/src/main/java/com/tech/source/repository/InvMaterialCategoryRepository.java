package com.tech.source.repository;

import com.tech.source.model.Company;
import com.tech.source.model.InvMaterialCategory;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface InvMaterialCategoryRepository extends JpaRepository<InvMaterialCategory, Long> {
    List<InvMaterialCategory> findByCompanyOrderByNameAsc(Company company);
    Optional<InvMaterialCategory> findByIdAndCompany(Long id, Company company);
    Optional<InvMaterialCategory> findByCompanyAndNameIgnoreCase(Company company, String name);
}
