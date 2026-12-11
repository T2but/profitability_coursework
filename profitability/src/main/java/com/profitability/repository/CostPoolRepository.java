package com.profitability.repository;

import com.profitability.domain.CostPool;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface CostPoolRepository extends JpaRepository<CostPool, Long> {

    List<CostPool> findByPeriod(LocalDate period);

    List<CostPool> findAllByOrderByPeriodDescNameAsc();

    boolean existsByNameAndPeriod(String name, LocalDate period);
}
