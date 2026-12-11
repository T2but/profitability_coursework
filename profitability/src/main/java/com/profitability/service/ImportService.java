package com.profitability.service;

import com.profitability.domain.Client;
import com.profitability.domain.CostPool;
import com.profitability.domain.Order;
import com.profitability.domain.OrderItem;
import com.profitability.domain.Payment;
import com.profitability.domain.Product;
import com.profitability.domain.enums.OrderStatus;
import com.profitability.integration.ErpClient;
import com.profitability.integration.ErpPayment;
import com.profitability.integration.ErpShipment;
import com.profitability.integration.ErpShipmentLine;
import com.profitability.repository.ClientRepository;
import com.profitability.repository.CostPoolRepository;
import com.profitability.repository.OrderItemRepository;
import com.profitability.repository.OrderRepository;
import com.profitability.repository.PaymentRepository;
import com.profitability.repository.ProductRepository;
import com.profitability.util.Money;
import com.profitability.web.dto.ErpStatusDto;
import com.profitability.web.dto.ImportResultDto;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Импорт отгрузок и оплат из внешней ERP (ключевой сквозной сценарий интеграции):
 * 1) запрос данных у ERP (при недоступности - ошибка 502 до любых изменений в БД);
 * 2) проверка и загрузка отгрузок как заказов SHIPPED с платежами (клиент по УНП, товар по артикулу);
 * 3) регистрация оплат; 4) пересчёт распределения затрат за затронутые месяцы.
 * Всё выполняется одной транзакцией. Повторный импорт идемпотентен (по externalId).
 */
@Service
@RequiredArgsConstructor
public class ImportService {

    private static final int MAX_DAYS = 93;
    private static final String SHIPMENT = "SHIPMENT";
    private static final String PAYMENT = "PAYMENT";

    private final ErpClient erp;
    private final OrderRepository orders;
    private final OrderItemRepository items;
    private final PaymentRepository payments;
    private final ClientRepository clients;
    private final ProductRepository products;
    private final CostPoolRepository pools;
    private final CostService costService;
    private final PaymentService paymentService;

    public ErpStatusDto status() {
        String problem = erp.ping();
        return new ErpStatusDto(problem == null, erp.baseUrl(), problem == null ? "ERP доступна" : problem);
    }

    @Transactional
    public ImportResultDto importFromErp(LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("Начало периода позже его окончания");
        }
        if (ChronoUnit.DAYS.between(from, to) > MAX_DAYS) {
            throw new IllegalArgumentException("Период импорта не может быть длиннее " + MAX_DAYS + " дней");
        }
        // 1. Обмен с ERP: любая ошибка здесь прерывает операцию до изменений в БД
        List<ErpShipment> shipments = erp.shipments(from, to);
        List<ErpPayment> erpPayments = erp.payments(from, to);

        List<ImportResultDto.Skipped> skipped = new ArrayList<>();
        int created = 0;
        int alreadyImported = 0;
        Set<YearMonth> months = new TreeSet<>();
        Set<String> seen = new HashSet<>();

        Set<String> skus = new HashSet<>();
        shipments.forEach(s -> {
            if (s.lines() != null) {
                s.lines().forEach(l -> skus.add(l.sku()));
            }
        });
        Map<String, Product> productBySku = products.findBySkuIn(skus).stream()
                .collect(Collectors.toMap(Product::getSku, p -> p));
        Map<String, Client> clientByUnp = new HashMap<>();

        // 2. Отгрузки -> заказы
        for (ErpShipment s : shipments) {
            String id = s.externalId();
            if (id == null || id.isBlank() || id.length() > 40) {
                skipped.add(new ImportResultDto.Skipped(SHIPMENT, id, "Некорректный внешний номер отгрузки"));
                continue;
            }
            if (!seen.add(id)) {
                skipped.add(new ImportResultDto.Skipped(SHIPMENT, id, "Дубликат номера в ответе ERP"));
                continue;
            }
            if (orders.existsByExternalId(id)) {
                alreadyImported++;
                continue;
            }
            Client client = clientByUnp.computeIfAbsent(String.valueOf(s.clientUnp()),
                    unp -> clients.findByUnp(unp).orElse(null));
            String problem = validate(s, client, productBySku);
            if (problem != null) {
                skipped.add(new ImportResultDto.Skipped(SHIPMENT, id, problem));
                continue;
            }
            createOrder(s, client, productBySku);
            created++;
            months.add(YearMonth.from(s.shipmentDate()));
        }

        // 3. Оплаты -> регистрация платежей
        Set<String> paymentIds = erpPayments.stream().map(ErpPayment::externalOrderId)
                .filter(x -> x != null).collect(Collectors.toSet());
        Map<String, Order> orderByExternal = paymentIds.isEmpty() ? new HashMap<>()
                : orders.findByExternalIdIn(paymentIds).stream()
                .collect(Collectors.toMap(Order::getExternalId, o -> o));
        int registered = 0;
        int alreadyPaid = 0;
        LocalDate today = LocalDate.now();
        for (ErpPayment ep : erpPayments) {
            Order order = orderByExternal.get(ep.externalOrderId());
            if (order == null) {
                skipped.add(new ImportResultDto.Skipped(PAYMENT, ep.externalOrderId(),
                        "Заказ не найден в системе (отгрузка не импортирована)"));
                continue;
            }
            Payment target = payments.findByOrder_Id(order.getId()).stream()
                    .filter(p -> p.getPaidDate() == null).findFirst().orElse(null);
            if (target == null) {
                alreadyPaid++;
                continue;
            }
            String problem = validatePayment(ep, target, order, today);
            if (problem != null) {
                skipped.add(new ImportResultDto.Skipped(PAYMENT, ep.externalOrderId(), problem));
                continue;
            }
            paymentService.pay(target.getId(), ep.paidDate());
            registered++;
        }

        // 4. Пересчёт распределения затрат за месяцы с новыми заказами
        int reallocated = 0;
        for (YearMonth ym : months) {
            for (CostPool pool : pools.findByPeriod(ym.atDay(1))) {
                costService.allocate(pool.getId());
                reallocated++;
            }
        }
        return new ImportResultDto(from, to, shipments.size(), created, alreadyImported, erpPayments.size(),
                registered, alreadyPaid, reallocated, months.stream().map(YearMonth::toString).toList(), skipped);
    }

    private String validate(ErpShipment s, Client client, Map<String, Product> bySku) {
        if (client == null) {
            return "Клиент с УНП " + s.clientUnp() + " не найден";
        }
        if (!client.isActive()) {
            return "Клиент отключён";
        }
        if (s.shipmentDate() == null) {
            return "Не указана дата отгрузки";
        }
        if (s.deliveryCost() == null || s.deliveryCost().signum() < 0) {
            return "Некорректная стоимость доставки";
        }
        if (s.lines() == null || s.lines().isEmpty()) {
            return "В отгрузке нет товарных строк";
        }
        Set<String> used = new HashSet<>();
        BigDecimal total = BigDecimal.ZERO;
        for (ErpShipmentLine l : s.lines()) {
            if (l.sku() == null || !bySku.containsKey(l.sku())) {
                return "Товар с артикулом " + l.sku() + " не найден";
            }
            if (!used.add(l.sku())) {
                return "Товар " + l.sku() + " повторяется в отгрузке";
            }
            if (l.quantity() == null || l.quantity().signum() <= 0 || l.price() == null || l.price().signum() < 0
                    || l.discountPct() == null || l.discountPct().signum() < 0
                    || l.discountPct().compareTo(BigDecimal.valueOf(100)) > 0) {
                return "Некорректные данные строки " + l.sku();
            }
            total = total.add(Money.lineTotal(l.quantity(), l.price(), l.discountPct()));
        }
        if (total.signum() <= 0) {
            return "Сумма отгрузки должна быть больше нуля";
        }
        return null;
    }

    private String validatePayment(ErpPayment ep, Payment target, Order order, LocalDate today) {
        if (ep.paidDate() == null || ep.amount() == null) {
            return "Не указана дата или сумма оплаты";
        }
        if (order.getStatus() != OrderStatus.SHIPPED) {
            return "Заказ не в статусе SHIPPED (" + order.getStatus() + ")";
        }
        if (target.getAmount().compareTo(ep.amount()) != 0) {
            return "Сумма оплаты " + ep.amount() + " не совпадает с суммой заказа " + target.getAmount();
        }
        if (ep.paidDate().isAfter(today) || ep.paidDate().isBefore(order.getOrderDate())) {
            return "Недопустимая дата оплаты " + ep.paidDate();
        }
        return null;
    }

    private void createOrder(ErpShipment s, Client client, Map<String, Product> bySku) {
        Order o = new Order();
        o.setClient(client);
        o.setOrderDate(s.shipmentDate());
        o.setDeliveryCost(s.deliveryCost());
        o.setStatus(OrderStatus.SHIPPED);
        o.setExternalId(s.externalId());
        orders.save(o);

        BigDecimal total = BigDecimal.ZERO;
        List<OrderItem> lines = new ArrayList<>();
        for (ErpShipmentLine l : s.lines()) {
            Product p = bySku.get(l.sku());
            OrderItem it = new OrderItem();
            it.setOrder(o);
            it.setProduct(p);
            it.setQuantity(l.quantity());
            it.setPrice(l.price());
            it.setDiscountPct(l.discountPct());
            it.setUnitCost(p.getUnitCost()); // ERP себестоимость не передаёт: берём из справочника товаров
            lines.add(it);
            total = total.add(Money.lineTotal(l.quantity(), l.price(), l.discountPct()));
        }
        items.saveAll(lines);

        Payment pay = new Payment();
        pay.setOrder(o);
        pay.setAmount(total);
        pay.setDueDate(s.shipmentDate().plusDays(client.getPaymentTermsDays()));
        payments.save(pay);
    }
}
