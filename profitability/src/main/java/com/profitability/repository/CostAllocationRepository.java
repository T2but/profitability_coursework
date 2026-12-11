package com.profitability.repository;

import com.profitability.domain.CostAllocation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

public interface CostAllocationRepository extends JpaRepository<CostAllocation, Long> {

    List<CostAllocation> findByPool_Id(Long poolId);

    List<CostAllocation> findByPool_IdIn(Collection<Long> poolIds);

    List<CostAllocation> findByClient_Id(Long clientId);

    /** Распределения пулов, период (первый день месяца) которых попадает в диапазон. */
    List<CostAllocation> findByPool_PeriodBetween(LocalDate from, LocalDate to);

    void deleteByPool_Id(Long poolId);
}
