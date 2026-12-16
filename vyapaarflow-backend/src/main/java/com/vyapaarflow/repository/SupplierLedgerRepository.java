package com.vyapaarflow.repository;

import com.vyapaarflow.entity.SupplierLedger;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SupplierLedgerRepository extends JpaRepository<SupplierLedger, Long> {
    List<SupplierLedger> findAllByBusinessIdAndSupplierIdOrderByCreatedAtDescIdDesc(Long businessId, Long supplierId);
}
