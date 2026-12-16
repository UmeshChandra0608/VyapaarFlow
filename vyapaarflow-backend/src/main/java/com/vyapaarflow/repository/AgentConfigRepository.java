package com.vyapaarflow.repository;

import com.vyapaarflow.entity.AgentConfig;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AgentConfigRepository extends JpaRepository<AgentConfig, Long> {
    List<AgentConfig> findAllByBusinessId(Long businessId);
    Optional<AgentConfig> findByBusinessIdAndAgentType(Long businessId, String agentType);
}
