package com.vyapaarflow.repository;

import com.vyapaarflow.entity.CustomerReminder;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CustomerReminderRepository extends JpaRepository<CustomerReminder, Long> {
    List<CustomerReminder> findTop50ByBusinessIdOrderByCreatedAtDescIdDesc(Long businessId);
    Optional<CustomerReminder> findByIdAndBusinessId(Long id, Long businessId);
    Optional<CustomerReminder> findByBusinessIdAndDedupKey(Long businessId, String dedupKey);
    List<CustomerReminder> findAllByBusinessIdAndAgentTaskId(Long businessId, Long agentTaskId);
}
