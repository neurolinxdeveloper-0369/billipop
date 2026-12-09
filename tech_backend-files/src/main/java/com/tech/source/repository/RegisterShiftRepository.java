package com.tech.source.repository;

import com.tech.source.model.RegisterShift;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface RegisterShiftRepository extends JpaRepository<RegisterShift, Long> {
    Optional<RegisterShift> findByCompanyIdAndBranchIdAndRegisterCodeAndBusinessDate(
            Long companyId, Long branchId, String registerCode, LocalDate businessDate);

    List<RegisterShift> findTop100ByCompanyIdAndBranchIdAndRegisterCodeAndClosedAtIsNotNullOrderByBusinessDateDesc(
            Long companyId, Long branchId, String registerCode);

    boolean existsByCompanyIdAndBranchIdAndRegisterCodeAndBusinessDateAndClosedAtIsNotNull(
            Long companyId, Long branchId, String registerCode, LocalDate businessDate);
}

