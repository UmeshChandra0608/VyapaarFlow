package com.vyapaarflow.repository;

import com.vyapaarflow.entity.Supplier;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SupplierRepository extends JpaRepository<Supplier, Long> {
    List<Supplier> findAllByBusinessIdOrderByNameAsc(Long businessId);
    Optional<Supplier> findByIdAndBusinessId(Long id, Long businessId);
}
