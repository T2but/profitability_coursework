package com.profitability.service;

import com.profitability.domain.Client;
import com.profitability.domain.CostAllocation;
import com.profitability.domain.Payment;
import com.profitability.domain.User;
import com.profitability.domain.enums.Segment;
import com.profitability.repository.ClientRepository;
import com.profitability.repository.CostAllocationRepository;
import com.profitability.security.AccessGuard;
import com.profitability.web.dto.PortfolioSummaryDto;
import com.profitability.web.dto.ProfitabilityDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("ProfitabilityService: формулы, Парето, фильтры, ограничение по менеджеру")
class ProfitabilityServiceTest {

    private static final String FROM = "2020-01";
    private static final String TO = "2020-01";

    @Mock PeriodDataService periodData;
    @Mock CostAllocationRepository allocations;
    @Mock ClientRepository clients;
    @Mock AccessGuard guard;
    @InjectMocks ProfitabilityService service;

    private final Map<Long, PeriodDataService.ClientData> data = new LinkedHashMap<>();
    private final List<Client> clientList = new ArrayList<>();
    private final List<CostAllocation> allocationList = new ArrayList<>();
    private User manager1;
    private User manager2;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "defaultRate", new BigDecimal("0.18"));
        manager1 = user(1L);
        manager2 = user(2L);
        when(guard.managerFilter()).thenReturn(null);
        when(periodData.collect(any(LocalDate.class), any(LocalDate.class))).thenReturn(data);
        when(allocations.findByPool_PeriodBetween(any(LocalDate.class), any(LocalDate.class))).thenReturn(allocationList);
        when(clients.findAllById(any())).thenReturn(clientList);
    }

    // ---------------------------------------------------------------- вспомогательные методы

    private static User user(long id) {
        User u = new User();
        u.setId(id);
        return u;
    }

    private Client client(long id, String name, User manager) {
        Client c = new Client();
        c.setId(id);
        c.setName(name);
        c.setSegment(Segment.A);
        c.setManager(manager);
        clientList.add(c);
        return c;
    }

    private PeriodDataService.ClientData data(Client c, String revenue, String cogs, String delivery) {
        PeriodDataService.ClientData d = new PeriodDataService.ClientData();
        d.revenue = new BigDecimal(revenue);
        d.cogs = new BigDecimal(cogs);
        d.delivery = new BigDecimal(delivery);
        data.put(c.getId(), d);
        return d;
    }

    private void allocation(Client c, String amount) {
        CostAllocation a = new CostAllocation();
        a.setClient(c);
        a.setAllocatedAmount(new BigDecimal(amount));
        allocationList.add(a);
    }

    private static Payment payment(String amount, LocalDate due, LocalDate paid) {
        Payment p = new Payment();
        p.setAmount(new BigDecimal(amount));
        p.setDueDate(due);
        p.setPaidDate(paid);
        return p;
    }

    private List<ProfitabilityDto> all() {
        return service.clients(FROM, TO, null, null, null, null, null);
    }

    // ---------------------------------------------------------------- формулы

    @Test
    @DisplayName("валовая маржа и чистая прибыль считаются по формулам")
    void grossAndNetProfit() {
        Client c = client(10, "Alpha", manager1);
        data(c, "1000", "600", "50");
        allocation(c, "100.00");

        ProfitabilityDto r = all().get(0);

        assertThat(r.revenue()).isEqualByComparingTo("1000.00");
        assertThat(r.cogs()).isEqualByComparingTo("600.00");
        assertThat(r.delivery()).isEqualByComparingTo("50.00");
        assertThat(r.grossMargin()).isEqualByComparingTo("350.00");
        assertThat(r.abcCost()).isEqualByComparingTo("100.00");
        assertThat(r.receivablesCost()).isEqualByComparingTo("0.00");
        assertThat(r.netProfit()).isEqualByComparingTo("250.00");
        assertThat(r.profitabilityPct()).isEqualByComparingTo("25.00");
        assertThat(r.loss()).isFalse();
    }

    @Test
    @DisplayName("затраты ABC нескольких пулов суммируются")
    void abcCostsAreSummed() {
        Client c = client(10, "Alpha", manager1);
        data(c, "1000", "0", "0");
        allocation(c, "30.10");
        allocation(c, "69.90");

        assertThat(all().get(0).abcCost()).isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("клиент без выручки, но с ABC-затратами попадает в список как убыточный")
    void clientWithOnlyAllocation() {
        Client c = client(10, "Idle", manager1);
        allocation(c, "40.00");

        ProfitabilityDto r = all().get(0);

        assertThat(r.revenue()).isEqualByComparingTo("0.00");
        assertThat(r.netProfit()).isEqualByComparingTo("-40.00");
        assertThat(r.profitabilityPct()).isEqualByComparingTo("0.00"); // деления на ноль нет
        assertThat(r.loss()).isTrue();
        assertThat(r.abcClass()).isEqualTo("C");
    }

    @Test
    @DisplayName("стоимость дебиторки: сумма × ставка × дни просрочки / 365")
    void receivablesCost() {
        LocalDate today = LocalDate.now();
        Client c = client(10, "Debtor", manager1);
        PeriodDataService.ClientData d = data(c, "5000", "0", "0");
        d.payments.add(payment("3650.00", today.minusDays(10), null));            // не оплачен, 10 дней: 3650·0,10·10/365 = 10,00
        d.payments.add(payment("7300.00", today.minusDays(20), today.minusDays(15))); // оплачен с опозданием 5 дней: 10,00
        d.payments.add(payment("1000.00", today.plusDays(5), null));              // срок не наступил: 0
        d.payments.add(payment("1000.00", today.minusDays(7), today.minusDays(7))); // оплачен день в день: 0

        ProfitabilityDto r = service.clients(FROM, TO, new BigDecimal("0.10"), null, null, null, null).get(0);

        assertThat(r.receivablesCost()).isEqualByComparingTo("20.00");
        assertThat(r.netProfit()).isEqualByComparingTo("4980.00");
    }

    @Test
    @DisplayName("при нулевой ставке стоимость дебиторки равна нулю")
    void zeroRate() {
        Client c = client(10, "Debtor", manager1);
        PeriodDataService.ClientData d = data(c, "5000", "0", "0");
        d.payments.add(payment("3650.00", LocalDate.now().minusDays(100), null));

        ProfitabilityDto r = service.clients(FROM, TO, BigDecimal.ZERO, null, null, null, null).get(0);

        assertThat(r.receivablesCost()).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("ставка вне диапазона 0..1 отвергается")
    void rateOutOfRange() {
        assertThatThrownBy(() -> service.clients(FROM, TO, new BigDecimal("1.5"), null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.clients(FROM, TO, new BigDecimal("-0.1"), null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ---------------------------------------------------------------- Парето

    @Test
    @DisplayName("классы Парето: A до 80 % накопленной прибыли, B до 95 %, остальные и убыточные — C")
    void paretoClasses() {
        String[] names = {"p500", "p300", "p100", "p50", "p10"};
        String[] net = {"500", "300", "100", "50", "10"};
        for (int i = 0; i < names.length; i++) {
            data(client(i + 1, names[i], manager1), net[i], "0", "0");
        }
        data(client(9, "loser", manager1), "0", "20", "0"); // чистая прибыль −20

        Map<String, String> classes = new LinkedHashMap<>();
        all().forEach(r -> classes.put(r.clientName(), r.abcClass()));

        // накопленная доля до клиента: 0 %, 52,1 %, 83,3 %, 93,8 %, 99,0 % (всего 960)
        assertThat(classes).containsEntry("p500", "A").containsEntry("p300", "A")
                .containsEntry("p100", "B").containsEntry("p50", "B")
                .containsEntry("p10", "C").containsEntry("loser", "C");
    }

    @Test
    @DisplayName("единственный прибыльный клиент — класс A")
    void singlePositiveClientIsA() {
        data(client(1, "Only", manager1), "100", "0", "0");
        assertThat(all().get(0).abcClass()).isEqualTo("A");
    }

    // ---------------------------------------------------------------- выборка

    @Test
    @DisplayName("по умолчанию сортировка по чистой прибыли по убыванию")
    void defaultSort() {
        data(client(1, "Low", manager1), "100", "0", "0");
        data(client(2, "High", manager1), "900", "0", "0");
        data(client(3, "Mid", manager1), "400", "0", "0");

        assertThat(all()).extracting(ProfitabilityDto::clientName).containsExactly("High", "Mid", "Low");
    }

    @Test
    @DisplayName("сортировка по названию — по возрастанию без учёта регистра")
    void sortByName() {
        data(client(1, "banana", manager1), "100", "0", "0");
        data(client(2, "Apple", manager1), "100", "0", "0");
        data(client(3, "cherry", manager1), "100", "0", "0");

        List<ProfitabilityDto> rows = service.clients(FROM, TO, null, null, null, null, "name");

        assertThat(rows).extracting(ProfitabilityDto::clientName).containsExactly("Apple", "banana", "cherry");
    }

    @Test
    @DisplayName("недопустимое поле сортировки отвергается")
    void invalidSort() {
        data(client(1, "A", manager1), "100", "0", "0");
        assertThatThrownBy(() -> service.clients(FROM, TO, null, null, null, null, "password,asc"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("фильтры: только убыточные, класс, поиск по названию")
    void filters() {
        data(client(1, "Good Trade", manager1), "1000", "0", "0");
        data(client(2, "Bad Trade", manager1), "0", "50", "0");
        data(client(3, "Other", manager1), "10", "0", "0");

        assertThat(service.clients(FROM, TO, null, true, null, null, null))
                .extracting(ProfitabilityDto::clientName).containsExactly("Bad Trade");
        assertThat(service.clients(FROM, TO, null, null, "a", null, null))
                .extracting(ProfitabilityDto::clientName).contains("Good Trade").doesNotContain("Bad Trade");
        assertThat(service.clients(FROM, TO, null, null, null, "TRADE", null))
                .extracting(ProfitabilityDto::clientName).containsExactlyInAnyOrder("Good Trade", "Bad Trade");
    }

    @Test
    @DisplayName("менеджер по продажам видит только своих клиентов")
    void salesSeesOnlyOwnClients() {
        data(client(1, "Mine", manager1), "100", "0", "0");
        data(client(2, "Foreign", manager2), "500", "0", "0");
        when(guard.managerFilter()).thenReturn(1L);

        assertThat(all()).extracting(ProfitabilityDto::clientName).containsExactly("Mine");
    }

    // ---------------------------------------------------------------- сводка

    @Test
    @DisplayName("сводка: итоги, число убыточных, классы, топы и динамика по месяцам")
    void summary() {
        Client a = client(1, "A", manager1);
        Client b = client(2, "B", manager1);
        data(a, "1000", "600", "50");
        allocation(a, "100.00"); // чистая прибыль A = 250
        data(b, "50", "60", "0");
        allocation(b, "5.00");   // чистая прибыль B = −15

        PortfolioSummaryDto s = service.summary(FROM, "2020-02", BigDecimal.ZERO);

        // два месяца → два пункта динамики; collect возвращает те же данные для каждого месяца и для периода
        assertThat(s.monthly()).hasSize(2);
        assertThat(s.clientsCount()).isEqualTo(2);
        assertThat(s.lossClientsCount()).isEqualTo(1);
        assertThat(s.revenue()).isEqualByComparingTo("1050.00");
        assertThat(s.netProfit()).isEqualByComparingTo("235.00");
        assertThat(s.classCounts()).containsEntry("A", 1L).containsEntry("B", 0L).containsEntry("C", 1L);
        assertThat(s.topProfitable()).extracting(ProfitabilityDto::clientName).containsExactly("A");
        assertThat(s.topLoss()).extracting(ProfitabilityDto::clientName).containsExactly("B");
        assertThat(s.profitabilityPct()).isEqualByComparingTo("22.38");
    }

    @Test
    @DisplayName("сводка без данных: нули и пустые списки")
    void emptySummary() {
        PortfolioSummaryDto s = service.summary(FROM, TO, null);

        assertThat(s.clientsCount()).isZero();
        assertThat(s.revenue()).isEqualByComparingTo("0");
        assertThat(s.profitabilityPct()).isEqualByComparingTo("0");
        assertThat(s.topProfitable()).isEmpty();
        assertThat(s.topLoss()).isEmpty();
    }
}
