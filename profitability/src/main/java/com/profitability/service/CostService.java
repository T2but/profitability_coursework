package com.profitability.service;

import com.profitability.domain.CostAllocation;
import com.profitability.domain.CostPool;
import com.profitability.domain.Client;
import com.profitability.domain.enums.DriverType;
import com.profitability.exception.BusinessRuleException;
import com.profitability.exception.NotFoundException;
import com.profitability.repository.ClientRepository;
import com.profitability.repository.CostAllocationRepository;
import com.profitability.repository.CostPoolRepository;
import com.profitability.util.Money;
import com.profitability.util.Periods;
import com.profitability.web.dto.AllocationDto;
import com.profitability.web.dto.AllocationResult;
import com.profitability.web.dto.CostPoolDto;
import com.profitability.web.dto.CostPoolRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Пулы косвенных затрат и их распределение по клиентам (ABC-костинг, блок-схема 1). */
@Service
@RequiredArgsConstructor
public class CostService {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final CostPoolRepository pools;
    private final CostAllocationRepository allocations;
    private final ClientRepository clients;
    private final PeriodDataService periodData;

    @Transactional(readOnly = true)
    public List<CostPoolDto> list(String period, DriverType driverType) {
        LocalDate first = (period == null || period.isBlank()) ? null : Periods.parse(period).atDay(1);
        List<CostPool> found = pools.findAllByOrderByPeriodDescNameAsc().stream()
                .filter(p -> first == null || p.getPeriod().equals(first))
                .filter(p -> driverType == null || p.getDriverType() == driverType)
                .toList();
        Map<Long, List<CostAllocation>> byPool = new HashMap<>();
        if (!found.isEmpty()) {
            byPool = allocations.findByPool_IdIn(found.stream().map(CostPool::getId).toList()).stream()
                    .collect(Collectors.groupingBy(a -> a.getPool().getId()));
        }
        Map<Long, List<CostAllocation>> grouped = byPool;
        return found.stream().map(p -> toDto(p, grouped.getOrDefault(p.getId(), List.of()))).toList();
    }

    @Transactional
    public CostPoolDto create(CostPoolRequest r) {
        LocalDate period = r.period().withDayOfMonth(1);
        String name = r.name().trim();
        if (pools.existsByNameAndPeriod(name, period)) {
            throw new BusinessRuleException("Пул «" + name + "» за " + YearMonth.from(period) + " уже существует");
        }
        CostPool p = new CostPool();
        apply(p, r, period);
        return toDto(pools.save(p), List.of());
    }

    @Transactional
    public CostPoolDto update(Long id, CostPoolRequest r) {
        CostPool p = find(id);
        LocalDate period = r.period().withDayOfMonth(1);
        String name = r.name().trim();
        boolean changedKey = !p.getName().equals(name) || !p.getPeriod().equals(period);
        if (changedKey && pools.existsByNameAndPeriod(name, period)) {
            throw new BusinessRuleException("Пул «" + name + "» за " + YearMonth.from(period) + " уже существует");
        }
        apply(p, r, period);
        return toDto(pools.save(p), allocations.findByPool_Id(id));
    }

    /** Удаление пула вместе с его распределением. */
    @Transactional
    public void delete(Long id) {
        CostPool p = find(id);
        allocations.deleteByPool_Id(id);
        allocations.flush();
        pools.delete(p);
        pools.flush();
    }

    @Transactional(readOnly = true)
    public List<AllocationDto> allocationsOf(Long poolId) {
        CostPool p = find(poolId);
        return allocations.findByPool_Id(poolId).stream()
                .map(a -> toDto(a, p.getAmount()))
                .sorted((a, b) -> b.allocatedAmount().compareTo(a.allocatedAmount()))
                .toList();
    }

    /**
     * Распределение одного пула по клиентам пропорционально драйверу за месяц пула.
     * Прежнее распределение пула заменяется (повторный запуск безопасен).
     */
    @Transactional
    public AllocationResult allocate(Long poolId) {
        CostPool pool = find(poolId);
        YearMonth ym = YearMonth.from(pool.getPeriod());
        Map<Long, PeriodDataService.ClientData> data = periodData.collect(ym.atDay(1), ym.atEndOfMonth());

        Map<Long, BigDecimal> drivers = new HashMap<>();
        BigDecimal total = BigDecimal.ZERO;
        for (Map.Entry<Long, PeriodDataService.ClientData> e : data.entrySet()) {
            BigDecimal v = driverValue(pool.getDriverType(), e.getValue());
            drivers.put(e.getKey(), v);
            total = total.add(v);
        }

        allocations.deleteByPool_Id(poolId);
        allocations.flush();

        List<CostAllocation> rows = new ArrayList<>();
        if (total.signum() > 0) {
            for (Map.Entry<Long, BigDecimal> e : drivers.entrySet()) {
                if (e.getValue().signum() <= 0) {
                    continue;
                }
                BigDecimal share = e.getValue().divide(total, 10, RoundingMode.HALF_UP);
                CostAllocation a = new CostAllocation();
                a.setPool(pool);
                a.setClient(clients.getReferenceById(e.getKey()));
                a.setDriverValue(e.getValue().setScale(4, RoundingMode.HALF_UP));
                a.setAllocatedAmount(Money.round2(pool.getAmount().multiply(share)));
                rows.add(a);
            }
            allocations.saveAll(rows);
        }
        return result(pool, total, allocations.findByPool_Id(poolId));
    }

    /** Распределение всех пулов месяца. */
    @Transactional
    public List<AllocationResult> allocatePeriod(String period) {
        LocalDate first = Periods.parse(period).atDay(1);
        List<CostPool> list = pools.findByPeriod(first);
        if (list.isEmpty()) {
            throw new NotFoundException("Нет пулов затрат за период " + period);
        }
        return list.stream().map(p -> allocate(p.getId())).toList();
    }

    private AllocationResult result(CostPool pool, BigDecimal driverTotal, List<CostAllocation> saved) {
        BigDecimal allocated = saved.stream().map(CostAllocation::getAllocatedAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        List<AllocationDto> rows = saved.stream().map(a -> toDto(a, pool.getAmount()))
                .sorted((a, b) -> b.allocatedAmount().compareTo(a.allocatedAmount())).toList();
        return new AllocationResult(pool.getId(), pool.getName(), YearMonth.from(pool.getPeriod()).toString(),
                pool.getDriverType().name(), driverTotal, pool.getAmount(), allocated,
                pool.getAmount().subtract(allocated), rows);
    }

    private static BigDecimal driverValue(DriverType type, PeriodDataService.ClientData d) {
        return switch (type) {
            case REVENUE -> d.revenue;
            case ORDERS_COUNT -> BigDecimal.valueOf(d.ordersCount);
            case LINES_COUNT -> BigDecimal.valueOf(d.linesCount);
        };
    }

    private CostPool find(Long id) {
        return pools.findById(id).orElseThrow(() -> new NotFoundException("Пул затрат не найден: " + id));
    }

    private static void apply(CostPool p, CostPoolRequest r, LocalDate period) {
        p.setName(r.name().trim());
        p.setPeriod(period);
        p.setAmount(r.amount());
        p.setDriverType(r.driverType());
    }

    private static CostPoolDto toDto(CostPool p, List<CostAllocation> rows) {
        BigDecimal sum = rows.stream().map(CostAllocation::getAllocatedAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new CostPoolDto(p.getId(), p.getName(), p.getPeriod(), p.getAmount(),
                p.getDriverType().name(), sum, rows.size());
    }

    private static AllocationDto toDto(CostAllocation a, BigDecimal poolAmount) {
        Client c = a.getClient();
        BigDecimal share = poolAmount.signum() == 0 ? BigDecimal.ZERO.setScale(2)
                : a.getAllocatedAmount().multiply(HUNDRED).divide(poolAmount, 2, RoundingMode.HALF_UP);
        return new AllocationDto(c.getId(), c.getName(), a.getDriverValue(), share, a.getAllocatedAmount());
    }
}
