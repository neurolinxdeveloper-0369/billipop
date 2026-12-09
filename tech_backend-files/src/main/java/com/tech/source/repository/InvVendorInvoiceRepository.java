package com.tech.source.repository;

import com.tech.source.model.Company;
import com.tech.source.model.InvVendor;
import com.tech.source.model.InvVendorInvoice;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface InvVendorInvoiceRepository extends JpaRepository<InvVendorInvoice, Long> {
    List<InvVendorInvoice> findByCompanyOrderByCreatedAtDesc(Company company);
    Optional<InvVendorInvoice> findByIdAndCompany(Long id, Company company);
    Optional<InvVendorInvoice> findByCompanyAndVendorAndInvoiceNumberIgnoreCase(Company company, InvVendor vendor, String invoiceNumber);
    Optional<InvVendorInvoice> findByCompanyAndFileSha256(Company company, String fileSha256);
}
