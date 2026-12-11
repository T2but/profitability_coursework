package com.erp.emulator.data;

import com.erp.emulator.dto.PaymentDto;
import com.erp.emulator.dto.ShipmentDto;
import com.erp.emulator.dto.ShipmentLineDto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Детерминированный генератор данных «учётной системы»: для одной и той же даты всегда выдаёт одни и те же
 * отгрузки с теми же номерами (поэтому повторный импорт не создаёт дубликатов).
 * Клиенты (УНП 190000001..190000010) и артикулы (SKU-1001..SKU-1008) совпадают с демо-данными основного
 * приложения. Часть отгрузок намеренно содержит неизвестный УНП или артикул, чтобы показать проверку данных.
 */
public class ErpDataGenerator {

    private static final DateTimeFormatter ID_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private record Profile(String unp, int[] discounts, int[] delivery, int minDelay, int maxDelay, boolean small) {
    }

    private static final List<Profile> CLIENTS = List.of(
            new Profile("190000001", new int[]{0, 2, 3}, new int[]{0, 15, 20, 25}, 1, 5, false),
            new Profile("190000002", new int[]{0, 2, 3}, new int[]{0, 15, 20, 25}, 1, 5, false),
            new Profile("190000003", new int[]{15, 18, 22}, new int[]{60, 80, 95, 120}, 40, 70, true),
            new Profile("190000004", new int[]{3, 5, 6}, new int[]{20, 30, 40}, 3, 10, false),
            new Profile("190000005", new int[]{3, 5, 6}, new int[]{20, 30, 40}, 3, 10, false),
            new Profile("190000006", new int[]{15, 18, 22}, new int[]{60, 80, 95, 120}, 40, 70, true),
            new Profile("190000007", new int[]{3, 5, 6}, new int[]{20, 30, 40}, 3, 10, false),
            new Profile("190000008", new int[]{15, 18, 22}, new int[]{60, 80, 95, 120}, 40, 70, true),
            new Profile("190000009", new int[]{0, 2, 3}, new int[]{0, 15, 20, 25}, 1, 5, false),
            new Profile("190000010", new int[]{15, 18, 22}, new int[]{60, 80, 95, 120}, 40, 70, true));

    private static final Map<String, BigDecimal> PRICES = new LinkedHashMap<>();

    static {
        PRICES.put("SKU-1001", new BigDecimal("1900.00"));
        PRICES.put("SKU-1002", new BigDecimal("495.00"));
        PRICES.put("SKU-1003", new BigDecimal("58.00"));
        PRICES.put("SKU-1004", new BigDecimal("24.00"));
        PRICES.put("SKU-1005", new BigDecimal("660.00"));
        PRICES.put("SKU-1006", new BigDecimal("9.50"));
        PRICES.put("SKU-1007", new BigDecimal("85.00"));
        PRICES.put("SKU-1008", new BigDecimal("7.80"));
    }

    /** Отгрузка вместе с датой оплаты (null - ещё не оплачена). */
    private record Generated(ShipmentDto shipment, LocalDate paidDate) {
    }

    public List<ShipmentDto> shipments(LocalDate from, LocalDate to) {
        return generate(from, to).stream().map(Generated::shipment).toList();
    }

    /** Оплаты по отгрузкам, отгруженным в диапазоне from..to; оплаты в будущем не выдаются. */
    public List<PaymentDto> payments(LocalDate from, LocalDate to, LocalDate today) {
        List<PaymentDto> result = new ArrayList<>();
        for (Generated g : generate(from, to)) {
            if (g.paidDate() != null && !g.paidDate().isAfter(today)) {
                result.add(new PaymentDto(g.shipment().externalId(), total(g.shipment()), g.paidDate()));
            }
        }
        return result;
    }

    private List<Generated> generate(LocalDate from, LocalDate to) {
        List<Generated> result = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            result.addAll(day(d));
        }
        return result;
    }

    private List<Generated> day(LocalDate date) {
        List<Generated> list = new ArrayList<>();
        if (date.getDayOfWeek() == DayOfWeek.SATURDAY || date.getDayOfWeek() == DayOfWeek.SUNDAY) {
            return list;
        }
        Random rnd = new Random(date.toEpochDay() * 1_000_003L + 17);
        int count = 1 + rnd.nextInt(3);
        for (int i = 0; i < count; i++) {
            Profile client = CLIENTS.get(rnd.nextInt(CLIENTS.size()));
            int linesCount = client.small() ? 1 + rnd.nextInt(2) : 1 + rnd.nextInt(3);
            List<String> skus = new ArrayList<>(PRICES.keySet());
            Collections.shuffle(skus, rnd);
            BigDecimal discount = BigDecimal.valueOf(client.discounts()[rnd.nextInt(client.discounts().length)])
                    .setScale(2);
            BigDecimal delivery = BigDecimal.valueOf(client.delivery()[rnd.nextInt(client.delivery().length)])
                    .setScale(2);
            List<ShipmentLineDto> lines = new ArrayList<>();
            for (int k = 0; k < linesCount; k++) {
                String sku = skus.get(k);
                boolean heavy = sku.equals("SKU-1001") || sku.equals("SKU-1005");
                int qty = client.small() ? 1 + rnd.nextInt(4) : (heavy ? 1 + rnd.nextInt(5) : 1 + rnd.nextInt(15));
                lines.add(new ShipmentLineDto(sku, BigDecimal.valueOf(qty).setScale(3), PRICES.get(sku), discount));
            }
            int delay = client.minDelay() + rnd.nextInt(client.maxDelay() - client.minDelay() + 1);
            // намеренно некорректные данные (детерминированно): неизвестный УНП и неизвестный артикул
            boolean unknownClient = i == 0 && date.getDayOfMonth() % 7 == 3;
            boolean unknownSku = i == 0 && date.getDayOfMonth() % 11 == 4;
            if (unknownSku) {
                lines.add(new ShipmentLineDto("SKU-9999", BigDecimal.ONE.setScale(3),
                        new BigDecimal("100.00"), BigDecimal.ZERO.setScale(2)));
            }
            String id = "ERP-" + date.format(ID_DATE) + "-" + String.format("%02d", i + 1);
            ShipmentDto s = new ShipmentDto(id, unknownClient ? "999999999" : client.unp(), date, delivery, lines);
            list.add(new Generated(s, date.plusDays(delay)));
        }
        return list;
    }

    /** Сумма отгрузки: те же правила округления, что и в основном приложении (по строкам, до 0,01). */
    static BigDecimal total(ShipmentDto s) {
        BigDecimal total = BigDecimal.ZERO;
        for (ShipmentLineDto l : s.lines()) {
            BigDecimal factor = BigDecimal.ONE.subtract(l.discountPct().divide(HUNDRED, 6, RoundingMode.HALF_UP));
            total = total.add(l.quantity().multiply(l.price()).multiply(factor).setScale(2, RoundingMode.HALF_UP));
        }
        return total;
    }
}
