package com.vyapaarflow.repository;

import com.vyapaarflow.entity.CustomerLedger;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CustomerLedgerRepository extends JpaRepository<CustomerLedger, Long> {
    List<CustomerLedger> findAllByBusinessIdAndCustomerIdOrderByCreatedAtDescIdDesc(Long businessId, Long customerId);
}
