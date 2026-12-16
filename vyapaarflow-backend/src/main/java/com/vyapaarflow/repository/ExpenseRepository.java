package com.vyapaarflow.repository;

import com.vyapaarflow.entity.Expense;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ExpenseRepository extends JpaRepository<Expense, Long> {
    List<Expense> findAllByBusinessIdOrderByExpenseDateDescIdDesc(Long businessId);
}
