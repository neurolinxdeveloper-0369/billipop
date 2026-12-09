package com.tech.source.controller;

import com.tech.source.model.Company;
import com.tech.source.model.SupportTicket;
import com.tech.source.model.User;
import com.tech.source.repository.CompanyRepository;
import com.tech.source.repository.SupportTicketRepository;
import com.tech.source.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Random;

@RestController
@RequestMapping("/api/support/tickets")
public class SupportTicketController {

    @Autowired private SupportTicketRepository ticketRepo;
    @Autowired private UserRepository userRepo;
    @Autowired private CompanyRepository companyRepo;

    private Company getUserCompany() {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        var userOpt = userRepo.findByEmail(email);
        if (userOpt.isPresent()) {
            User user = userOpt.get();
            if (user.getCompany() != null) return user.getCompany();
            if (user.getRole() != null && user.getRole().getCompany() != null) return user.getRole().getCompany();
        }
        return companyRepo.findAll().stream().findFirst().orElse(null);
    }

    @GetMapping
    public ResponseEntity<?> getTickets() {
        Company company = getUserCompany();
        if (company == null) return ResponseEntity.status(403).body(Map.of("message", "Company not found"));
        return ResponseEntity.ok(ticketRepo.findByCompanyOrderByCreatedAtDesc(company));
    }

    @PostMapping
    public ResponseEntity<?> createTicket(@RequestBody Map<String, Object> payload) {
        Company company = getUserCompany();
        if (company == null) return ResponseEntity.status(403).body(Map.of("message", "Company not found"));

        SupportTicket ticket = new SupportTicket();
        ticket.setCompany(company);
        
        String tktNum = "TKT-" + (10000 + new Random().nextInt(90000));
        ticket.setTicketNumber(tktNum);
        
        if (payload.containsKey("subject") && payload.get("subject") != null) {
            ticket.setSubject(payload.get("subject").toString());
        }
        if (payload.containsKey("category") && payload.get("category") != null) {
            ticket.setCategory(payload.get("category").toString());
        }
        if (payload.containsKey("priority") && payload.get("priority") != null) {
            ticket.setPriority(payload.get("priority").toString());
        }
        if (payload.containsKey("description") && payload.get("description") != null) {
            ticket.setDescription(payload.get("description").toString());
        }
        if (payload.containsKey("contactName") && payload.get("contactName") != null) {
            ticket.setContactName(payload.get("contactName").toString());
        }
        if (payload.containsKey("contactPhone") && payload.get("contactPhone") != null) {
            ticket.setContactPhone(payload.get("contactPhone").toString());
        }
        if (payload.containsKey("contactEmail") && payload.get("contactEmail") != null) {
            ticket.setContactEmail(payload.get("contactEmail").toString());
        }
        
        ticket.setStatus("Open");
        ticket.setCreatedAt(LocalDateTime.now());
        ticket.setUpdatedAt(LocalDateTime.now());

        return ResponseEntity.ok(ticketRepo.save(ticket));
    }

    @PutMapping("/{id}/status")
    public ResponseEntity<?> updateStatus(@PathVariable Long id, @RequestBody Map<String, String> payload) {
        return ticketRepo.findById(id).map(ticket -> {
            if (payload.containsKey("status") && payload.get("status") != null) {
                ticket.setStatus(payload.get("status"));
                ticket.setUpdatedAt(LocalDateTime.now());
                ticketRepo.save(ticket);
            }
            return ResponseEntity.ok(ticket);
        }).orElse(ResponseEntity.notFound().build());
    }
}
