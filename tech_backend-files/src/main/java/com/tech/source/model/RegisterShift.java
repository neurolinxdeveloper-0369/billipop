package com.tech.source.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "pos_register_shifts", uniqueConstraints = @UniqueConstraint(
        columnNames = {"company_id", "branch_id", "register_code", "business_date"}))
public class RegisterShift {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    @Column(name = "company_id", nullable = false)
    public Long companyId;
    @Column(name = "branch_id", nullable = false)
    public Long branchId;
    @Column(nullable = false, length = 32)
    public String registerCode;
    @Column(nullable = false)
    public LocalDate businessDate;
    @Column(nullable = false, precision = 14, scale = 2)
    public BigDecimal openingCash;
    @Column(nullable = false)
    public Instant openedAt;
    @Column(nullable = false)
    public String openedBy;
    public Instant closedAt;
    public String closedBy;
    @Column(columnDefinition = "text", nullable = false)
    public String movements = "[]";
    @Column(columnDefinition = "text", nullable = false)
    public String expenses = "[]";
    @Column(columnDefinition = "text")
    public String closingSnapshot;

    public static String normalizeCode(String code) {
        String normalized = code == null || code.isBlank() ? "MAIN" : code.trim().toUpperCase(java.util.Locale.ROOT);
        if (!normalized.matches("[A-Z0-9][A-Z0-9_-]{0,31}")) {
            throw new IllegalArgumentException("Use a register code of up to 32 letters, numbers, hyphens or underscores.");
        }
        return normalized;
    }
}

