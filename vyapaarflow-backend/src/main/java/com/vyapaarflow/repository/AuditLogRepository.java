package com.vyapaarflow.repository;

import com.vyapaarflow.entity.AuditLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {
    List<AuditLog> findTop50ByBusinessIdOrderByCreatedAtDesc(Long businessId);
    List<AuditLog> findTop100ByBusinessIdAndEntityTypeOrderByCreatedAtDescIdDesc(Long businessId, String entityType);
}
