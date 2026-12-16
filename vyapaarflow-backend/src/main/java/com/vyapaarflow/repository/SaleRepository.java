package com.vyapaarflow.repository;

import com.vyapaarflow.entity.Sale;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SaleRepository extends JpaRepository<Sale, Long> {
    List<Sale> findAllByBusinessIdOrderBySaleDateDescIdDesc(Long businessId);
    Optional<Sale> findByIdAndBusinessId(Long id, Long businessId);
    List<Sale> findAllByBusinessIdAndCustomerIdOrderBySaleDateAscIdAsc(Long businessId, Long customerId);
    boolean existsByBusinessIdAndInvoiceNumberIgnoreCase(Long businessId, String invoiceNumber);
}
