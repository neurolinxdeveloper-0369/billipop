package com.tech.source.repository;

import com.tech.source.model.Company;
import com.tech.source.model.InvWasteEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface InvWasteEntryRepository extends JpaRepository<InvWasteEntry, Long> {
    List<InvWasteEntry> findByCompanyOrderByRecordedAtDesc(Company company);
    Optional<InvWasteEntry> findByIdAndCompany(Long id, Company company);
}
