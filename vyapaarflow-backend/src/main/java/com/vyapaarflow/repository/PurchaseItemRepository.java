package com.vyapaarflow.repository;

import com.vyapaarflow.entity.PurchaseItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PurchaseItemRepository extends JpaRepository<PurchaseItem, Long> {
    List<PurchaseItem> findAllByBusinessIdAndPurchaseId(Long businessId, Long purchaseId);
}
