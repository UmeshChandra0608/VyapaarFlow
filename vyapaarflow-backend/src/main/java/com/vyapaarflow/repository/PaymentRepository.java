package com.vyapaarflow.repository;

import com.vyapaarflow.entity.Payment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, Long> {
    List<Payment> findAllByBusinessIdOrderByPaymentDateDescIdDesc(Long businessId);
    Optional<Payment> findByIdAndBusinessId(Long id, Long businessId);
    List<Payment> findAllByBusinessIdAndCustomerIdOrderByPaymentDateDescIdDesc(Long businessId, Long customerId);
    List<Payment> findAllByBusinessIdAndSupplierIdOrderByPaymentDateDescIdDesc(Long businessId, Long supplierId);
    boolean existsByBusinessIdAndIdempotencyKey(Long businessId, String idempotencyKey);
}
