package com.vyapaarflow.repository;

import com.vyapaarflow.entity.Category;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CategoryRepository extends JpaRepository<Category, Long> {
    List<Category> findAllByBusinessIdOrderByNameAsc(Long businessId);
    Optional<Category> findByIdAndBusinessId(Long id, Long businessId);
    boolean existsByBusinessIdAndNameIgnoreCase(Long businessId, String name);
}
