package com.vyapaarflow.repository;

import com.vyapaarflow.entity.Purchase;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PurchaseRepository extends JpaRepository<Purchase, Long> {
    List<Purchase> findAllByBusinessIdOrderByPurchaseDateDescIdDesc(Long businessId);
    Optional<Purchase> findByIdAndBusinessId(Long id, Long businessId);
    List<Purchase> findAllByBusinessIdAndSupplierIdOrderByPurchaseDateAscIdAsc(Long businessId, Long supplierId);
    boolean existsByBusinessIdAndInvoiceNumberIgnoreCase(Long businessId, String invoiceNumber);
}
