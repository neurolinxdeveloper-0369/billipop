package com.tech.source.repository;

import com.tech.source.model.Company;
import com.tech.source.model.InvVendor;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface InvVendorRepository extends JpaRepository<InvVendor, Long> {
    List<InvVendor> findByCompanyOrderByNameAsc(Company company);
    Optional<InvVendor> findByIdAndCompany(Long id, Company company);
}
