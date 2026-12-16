package com.vyapaarflow.repository;

import com.vyapaarflow.entity.Product;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ProductRepository extends JpaRepository<Product, Long> {
    List<Product> findAllByBusinessIdOrderByNameAsc(Long businessId);
    Optional<Product> findByIdAndBusinessId(Long id, Long businessId);
    boolean existsByBusinessIdAndSkuIgnoreCase(Long businessId, String sku);
}
