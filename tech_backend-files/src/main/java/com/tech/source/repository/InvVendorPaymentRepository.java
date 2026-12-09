package com.tech.source.repository;

import com.tech.source.model.Company;
import com.tech.source.model.InvVendorPayment;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface InvVendorPaymentRepository extends JpaRepository<InvVendorPayment, Long> {
    List<InvVendorPayment> findByCompanyOrderByPaymentDateDescIdDesc(Company company);
}
