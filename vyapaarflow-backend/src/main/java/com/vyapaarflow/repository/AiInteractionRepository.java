package com.vyapaarflow.repository;

import com.vyapaarflow.entity.AiInteraction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AiInteractionRepository extends JpaRepository<AiInteraction, Long> {
    List<AiInteraction> findTop25ByBusinessIdOrderByCreatedAtDesc(Long businessId);
}
