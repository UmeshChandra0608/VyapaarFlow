package com.vyapaarflow.repository;

import com.vyapaarflow.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByEmailIgnoreCase(String email);
    boolean existsByEmailIgnoreCase(String email);
    List<User> findAllByBusinessId(Long businessId);
    Optional<User> findByIdAndBusinessId(Long id, Long businessId);
}
