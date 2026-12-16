package com.vyapaarflow.service;

import com.vyapaarflow.entity.AuditLog;
import com.vyapaarflow.repository.AuditLogRepository;
import org.springframework.stereotype.Service;

/**
 * Records business-scoped audit events for authentication, settings, and agent actions.
 */
@Service
public class AuditLogService {

    private final AuditLogRepository auditLogRepository;

    public AuditLogService(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    public void log(Long businessId, Long userId, String action, String entityType, Long entityId, String details) {
        AuditLog entry = new AuditLog();
        entry.setBusinessId(businessId);
        entry.setUserId(userId);
        entry.setAction(action);
        entry.setEntityType(entityType);
        entry.setEntityId(entityId);
        entry.setDetails(details);
        auditLogRepository.save(entry);
    }
}
