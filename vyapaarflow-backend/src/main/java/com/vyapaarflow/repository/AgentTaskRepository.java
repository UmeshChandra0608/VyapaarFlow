package com.vyapaarflow.repository;

import com.vyapaarflow.entity.AgentTask;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AgentTaskRepository extends JpaRepository<AgentTask, Long> {
    List<AgentTask> findTop50ByBusinessIdOrderByExecutedAtDesc(Long businessId);
    Optional<AgentTask> findByIdAndBusinessId(Long id, Long businessId);
    Optional<AgentTask> findByBusinessIdAndDedupKey(Long businessId, String dedupKey);
}
