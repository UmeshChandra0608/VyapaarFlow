package com.vyapaarflow.repository;

import com.vyapaarflow.entity.SaleItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SaleItemRepository extends JpaRepository<SaleItem, Long> {
    List<SaleItem> findAllByBusinessIdAndSaleId(Long businessId, Long saleId);
    List<SaleItem> findAllByBusinessId(Long businessId);
}
