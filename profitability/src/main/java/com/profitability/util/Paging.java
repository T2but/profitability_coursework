package com.profitability.util;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.Map;

/** Построение Pageable из параметров page/size/sort с белым списком полей сортировки. */
public final class Paging {

    private Paging() {
    }

    /**
     * @param sort    строка вида "name,asc" или "date,desc"
     * @param allowed допустимые ключи сортировки -> путь свойства сущности
     */
    public static Pageable request(Integer page, Integer size, String sort,
                                   Map<String, String> allowed, String defaultSort) {
        int p = page == null ? 0 : Math.max(0, page);
        int s = size == null ? 20 : Math.min(Math.max(1, size), 200);
        String spec = (sort == null || sort.isBlank()) ? defaultSort : sort;
        String[] parts = spec.split(",");
        String key = parts[0].trim();
        String property = allowed.get(key);
        if (property == null) {
            throw new IllegalArgumentException("Недопустимое поле сортировки: " + key
                    + " (допустимо: " + String.join(", ", allowed.keySet()) + ")");
        }
        Sort.Direction dir = parts.length > 1 && "desc".equalsIgnoreCase(parts[1].trim())
                ? Sort.Direction.DESC : Sort.Direction.ASC;
        Sort order = Sort.by(dir, property);
        if (!"id".equals(property)) {
            order = order.and(Sort.by(Sort.Direction.ASC, "id"));
        }
        return PageRequest.of(p, s, order);
    }
}
