package com.vyapaarflow.repository;

import com.vyapaarflow.entity.StockMovement;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface StockMovementRepository extends JpaRepository<StockMovement, Long> {
    List<StockMovement> findTop100ByBusinessIdOrderByCreatedAtDesc(Long businessId);
    List<StockMovement> findTop50ByBusinessIdAndProductIdOrderByCreatedAtDesc(Long businessId, Long productId);
}
