package com.tech.source.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tech.source.model.Branch;
import com.tech.source.model.Company;
import com.tech.source.model.InvAuditLog;
import com.tech.source.repository.InvAuditLogRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class InventoryAuditService {

    private static final Logger log = LoggerFactory.getLogger(InventoryAuditService.class);

    private final InvAuditLogRepository auditLogRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public InventoryAuditService(@Autowired(required = false) InvAuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    @Transactional
    public void record(
            Company company,
            Branch branch,
            String module,
            String action,
            String entityType,
            Long entityId,
            String actor,
            String actorRole,
            String summary,
            Object beforeState,
            Object afterState) {
        if (auditLogRepository == null || company == null) {
            return;
        }
        try {
            InvAuditLog entry = new InvAuditLog();
            entry.setCompany(company);
            entry.setBranch(branch);
            entry.setModule(module != null ? module : "INVENTORY");
            entry.setAction(action != null ? action : "UPDATE");
            entry.setEntityType(entityType);
            entry.setEntityId(entityId);
            entry.setActor(actor != null && !actor.isBlank() ? actor : "system");
            entry.setActorRole(actorRole);
            entry.setSummary(summary != null && summary.length() > 500 ? summary.substring(0, 500) : summary);
            entry.setBeforeState(toJsonSafe(beforeState));
            entry.setAfterState(toJsonSafe(afterState));
            entry.setCreatedAt(LocalDateTime.now(ZoneOffset.UTC));
            auditLogRepository.save(entry);
        } catch (Exception e) {
            log.warn("Failed to persist inventory audit log: {}", e.getMessage());
        }
    }

    public List<Map<String, Object>> listAuditLogs(Company company) {
        if (auditLogRepository == null) {
            return List.of();
        }
        return auditLogRepository.findTop200ByCompanyOrderByCreatedAtDescIdDesc(company).stream().map(a -> {
            Map<String, Object> dto = new LinkedHashMap<>();
            dto.put("id", a.getId());
            dto.put("branchId", a.getBranch() != null ? a.getBranch().getId() : null);
            dto.put("branchName", a.getBranch() != null ? a.getBranch().getName() : "All Branches");
            dto.put("module", a.getModule());
            dto.put("action", a.getAction());
            dto.put("entityType", a.getEntityType());
            dto.put("entityId", a.getEntityId());
            dto.put("actor", a.getActor());
            dto.put("actorRole", a.getActorRole());
            dto.put("summary", a.getSummary());
            dto.put("beforeState", a.getBeforeState());
            dto.put("afterState", a.getAfterState());
            dto.put("createdAt", a.getCreatedAt());
            return dto;
        }).toList();
    }

    private String toJsonSafe(Object obj) {
        if (obj == null) return null;
        if (obj instanceof String s) return s;
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return String.valueOf(obj);
        }
    }
}
