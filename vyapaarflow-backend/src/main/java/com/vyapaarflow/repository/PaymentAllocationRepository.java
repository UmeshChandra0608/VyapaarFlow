package com.vyapaarflow.repository;

import com.vyapaarflow.entity.PaymentAllocation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PaymentAllocationRepository extends JpaRepository<PaymentAllocation, Long> {
    List<PaymentAllocation> findAllByBusinessIdAndPaymentId(Long businessId, Long paymentId);
}
