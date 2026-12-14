package com.profitability.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Paging: параметры страницы и белый список сортировки")
class PagingTest {

    private static final Map<String, String> ALLOWED = Map.of("name", "name", "id", "id", "date", "orderDate");

    @Test
    @DisplayName("значения по умолчанию: страница 0, размер 20, сортировка по умолчанию")
    void defaults() {
        Pageable p = Paging.request(null, null, null, ALLOWED, "name,asc");
        assertThat(p.getPageNumber()).isZero();
        assertThat(p.getPageSize()).isEqualTo(20);
        assertThat(p.getSort().getOrderFor("name").getDirection()).isEqualTo(Sort.Direction.ASC);
        assertThat(p.getSort().getOrderFor("id")).isNotNull(); // вторичная сортировка для стабильности страниц
    }

    @Test
    @DisplayName("размер ограничивается диапазоном 1..200, номер страницы не отрицателен")
    void clamps() {
        assertThat(Paging.request(-5, 1000, null, ALLOWED, "name,asc").getPageSize()).isEqualTo(200);
        assertThat(Paging.request(-5, 1000, null, ALLOWED, "name,asc").getPageNumber()).isZero();
        assertThat(Paging.request(3, 0, null, ALLOWED, "name,asc").getPageSize()).isEqualTo(1);
        assertThat(Paging.request(3, 50, null, ALLOWED, "name,asc").getPageNumber()).isEqualTo(3);
    }

    @Test
    @DisplayName("ключ сортировки отображается на свойство сущности, направление desc учитывается")
    void mapsKeyAndDirection() {
        Pageable p = Paging.request(0, 10, "date,desc", ALLOWED, "name,asc");
        assertThat(p.getSort().getOrderFor("orderDate").getDirection()).isEqualTo(Sort.Direction.DESC);
        assertThat(p.getSort().getOrderFor("id").getDirection()).isEqualTo(Sort.Direction.ASC);
    }

    @Test
    @DisplayName("сортировка по id не дублирует вторичный ключ")
    void idSortHasSingleOrder() {
        Pageable p = Paging.request(0, 10, "id,desc", ALLOWED, "name,asc");
        assertThat(p.getSort().stream().count()).isEqualTo(1);
    }

    @Test
    @DisplayName("недопустимое поле сортировки отвергается")
    void rejectsUnknownSort() {
        assertThatThrownBy(() -> Paging.request(0, 10, "password,asc", ALLOWED, "name,asc"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
