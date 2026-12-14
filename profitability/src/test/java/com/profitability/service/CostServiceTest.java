package com.profitability.service;

import com.profitability.domain.Client;
import com.profitability.domain.CostAllocation;
import com.profitability.domain.CostPool;
import com.profitability.domain.enums.DriverType;
import com.profitability.exception.BusinessRuleException;
import com.profitability.exception.NotFoundException;
import com.profitability.repository.ClientRepository;
import com.profitability.repository.CostAllocationRepository;
import com.profitability.repository.CostPoolRepository;
import com.profitability.web.dto.AllocationResult;
import com.profitability.web.dto.CostPoolDto;
import com.profitability.web.dto.CostPoolRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("CostService: распределение пулов затрат по клиентам (ABC)")
class CostServiceTest {

    private static final LocalDate JAN = LocalDate.of(2020, 1, 1);

    @Mock CostPoolRepository pools;
    @Mock CostAllocationRepository allocations;
    @Mock ClientRepository clients;
    @Mock PeriodDataService periodData;
    @InjectMocks CostService service;

    private final Map<Long, PeriodDataService.ClientData> data = new LinkedHashMap<>();
    private final List<CostAllocation> saved = new ArrayList<>();

    @BeforeEach
    void setUp() {
        when(periodData.collect(LocalDate.of(2020, 1, 1), LocalDate.of(2020, 1, 31))).thenReturn(data);
        when(allocations.saveAll(any())).thenAnswer(inv -> {
            Iterable<CostAllocation> rows = inv.getArgument(0);
            rows.forEach(saved::add);
            return saved;
        });
        when(allocations.findByPool_Id(1L)).thenAnswer(inv -> new ArrayList<>(saved));
        when(pools.save(any(CostPool.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private CostPool pool(String amount, DriverType type) {
        CostPool p = new CostPool();
        p.setId(1L);
        p.setName("Rent");
        p.setPeriod(JAN);
        p.setAmount(new BigDecimal(amount));
        p.setDriverType(type);
        when(pools.findById(1L)).thenReturn(Optional.of(p));
        return p;
    }

    private void client(long id, String revenue, long orders, long lines) {
        Client c = new Client();
        c.setId(id);
        c.setName("Client " + id);
        when(clients.getReferenceById(id)).thenReturn(c);
        PeriodDataService.ClientData d = new PeriodDataService.ClientData();
        d.revenue = new BigDecimal(revenue);
        d.ordersCount = orders;
        d.linesCount = lines;
        data.put(id, d);
    }

    // ---------------------------------------------------------------- распределение

    @Test
    @DisplayName("драйвер REVENUE: суммы пропорциональны выручке клиентов")
    void revenueDriver() {
        pool("1000.00", DriverType.REVENUE);
        client(10, "100", 1, 1);
        client(20, "300", 1, 1);

        AllocationResult r = service.allocate(1L);

        assertThat(r.driverTotal()).isEqualByComparingTo("400");
        assertThat(r.allocatedTotal()).isEqualByComparingTo("1000.00");
        assertThat(r.difference()).isEqualByComparingTo("0.00");
        assertThat(r.rows()).hasSize(2);
        assertThat(r.rows().get(0).clientId()).isEqualTo(20L); // строки отсортированы по убыванию суммы
        assertThat(r.rows().get(0).allocatedAmount()).isEqualByComparingTo("750.00");
        assertThat(r.rows().get(1).allocatedAmount()).isEqualByComparingTo("250.00");
        assertThat(r.rows().get(0).sharePct()).isEqualByComparingTo("75.00");
    }

    @Test
    @DisplayName("драйвер ORDERS_COUNT: суммы пропорциональны числу заказов")
    void ordersDriver() {
        pool("100.00", DriverType.ORDERS_COUNT);
        client(10, "9999", 1, 5);
        client(20, "1", 3, 1);

        AllocationResult r = service.allocate(1L);

        assertThat(r.rows().get(0).allocatedAmount()).isEqualByComparingTo("75.00");
        assertThat(r.rows().get(1).allocatedAmount()).isEqualByComparingTo("25.00");
    }

    @Test
    @DisplayName("драйвер LINES_COUNT: суммы пропорциональны числу строк заказов")
    void linesDriver() {
        pool("100.00", DriverType.LINES_COUNT);
        client(10, "1", 9, 1);
        client(20, "1", 1, 4);

        AllocationResult r = service.allocate(1L);

        assertThat(r.rows().get(0).clientId()).isEqualTo(20L);
        assertThat(r.rows().get(0).allocatedAmount()).isEqualByComparingTo("80.00");
        assertThat(r.rows().get(1).allocatedAmount()).isEqualByComparingTo("20.00");
    }

    @Test
    @DisplayName("копейки округления остаются в поле difference, а не теряются молча")
    void roundingDifference() {
        pool("100.00", DriverType.ORDERS_COUNT);
        client(10, "1", 1, 1);
        client(20, "1", 1, 1);
        client(30, "1", 1, 1);

        AllocationResult r = service.allocate(1L);

        assertThat(r.rows()).allSatisfy(row -> assertThat(row.allocatedAmount()).isEqualByComparingTo("33.33"));
        assertThat(r.allocatedTotal()).isEqualByComparingTo("99.99");
        assertThat(r.difference()).isEqualByComparingTo("0.01");
    }

    @Test
    @DisplayName("клиент с нулевым драйвером затрат не получает")
    void zeroDriverClientSkipped() {
        pool("100.00", DriverType.REVENUE);
        client(10, "500", 1, 1);
        client(20, "0", 1, 1);

        AllocationResult r = service.allocate(1L);

        assertThat(r.rows()).hasSize(1);
        assertThat(r.rows().get(0).clientId()).isEqualTo(10L);
        assertThat(r.rows().get(0).allocatedAmount()).isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("если у всех клиентов драйвер равен нулю, ничего не распределяется, разница = сумма пула")
    void noDrivers() {
        pool("100.00", DriverType.REVENUE);
        client(10, "0", 0, 0);

        AllocationResult r = service.allocate(1L);

        assertThat(r.rows()).isEmpty();
        assertThat(r.allocatedTotal()).isEqualByComparingTo("0");
        assertThat(r.difference()).isEqualByComparingTo("100.00");
        verify(allocations, never()).saveAll(any());
    }

    @Test
    @DisplayName("пул без заказов за месяц: распределять нечего")
    void noOrdersInPeriod() {
        pool("100.00", DriverType.REVENUE);

        AllocationResult r = service.allocate(1L);

        assertThat(r.rows()).isEmpty();
        assertThat(r.difference()).isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("повторное распределение сначала удаляет прежний результат пула")
    void reallocationReplacesPrevious() {
        pool("100.00", DriverType.REVENUE);
        client(10, "100", 1, 1);

        service.allocate(1L);

        verify(allocations).deleteByPool_Id(1L);
    }

    @Test
    @DisplayName("несуществующий пул — NotFoundException")
    void unknownPool() {
        when(pools.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.allocate(99L)).isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("распределение месяца без пулов — NotFoundException")
    void allocatePeriodWithoutPools() {
        when(pools.findByPeriod(LocalDate.of(2020, 2, 1))).thenReturn(List.of());

        assertThatThrownBy(() -> service.allocatePeriod("2020-02")).isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("распределение месяца обрабатывает каждый пул")
    void allocatePeriod() {
        CostPool p = pool("100.00", DriverType.REVENUE);
        client(10, "100", 1, 1);
        when(pools.findByPeriod(JAN)).thenReturn(List.of(p));

        List<AllocationResult> results = service.allocatePeriod("2020-01");

        assertThat(results).hasSize(1);
        assertThat(results.get(0).allocatedTotal()).isEqualByComparingTo("100.00");
    }

    // ---------------------------------------------------------------- создание пулов

    @Test
    @DisplayName("период пула нормализуется до первого дня месяца")
    void createNormalizesPeriod() {
        when(pools.existsByNameAndPeriod("Rent", JAN)).thenReturn(false);

        CostPoolDto dto = service.create(new CostPoolRequest(" Rent ", LocalDate.of(2020, 1, 15),
                new BigDecimal("500.00"), DriverType.REVENUE));

        assertThat(dto.period()).isEqualTo(JAN);
        assertThat(dto.name()).isEqualTo("Rent");
        assertThat(dto.allocatedClients()).isZero();
    }

    @Test
    @DisplayName("пул с тем же названием за тот же месяц создать нельзя")
    void createDuplicate() {
        when(pools.existsByNameAndPeriod("Rent", JAN)).thenReturn(true);

        assertThatThrownBy(() -> service.create(new CostPoolRequest("Rent", LocalDate.of(2020, 1, 31),
                new BigDecimal("500.00"), DriverType.REVENUE))).isInstanceOf(BusinessRuleException.class);
        verify(pools, never()).save(any(CostPool.class));
    }
}
