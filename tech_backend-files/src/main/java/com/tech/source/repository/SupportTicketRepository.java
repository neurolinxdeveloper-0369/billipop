package com.tech.source.repository;

import com.tech.source.model.Company;
import com.tech.source.model.SupportTicket;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface SupportTicketRepository extends JpaRepository<SupportTicket, Long> {
    List<SupportTicket> findByCompanyOrderByCreatedAtDesc(Company company);
}
