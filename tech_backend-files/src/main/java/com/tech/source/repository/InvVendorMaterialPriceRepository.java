package com.tech.source.repository;

import com.tech.source.model.Company;
import com.tech.source.model.InvMaterial;
import com.tech.source.model.InvVendor;
import com.tech.source.model.InvVendorMaterialPrice;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface InvVendorMaterialPriceRepository extends JpaRepository<InvVendorMaterialPrice, Long> {
    List<InvVendorMaterialPrice> findByCompany(Company company);
    List<InvVendorMaterialPrice> findByCompanyAndVendor(Company company, InvVendor vendor);
    Optional<InvVendorMaterialPrice> findByVendorAndMaterial(InvVendor vendor, InvMaterial material);
}
