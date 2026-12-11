package com.profitability.repository;

import com.profitability.domain.OrderItem;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface OrderItemRepository extends JpaRepository<OrderItem, Long> {

    List<OrderItem> findByOrder_Id(Long orderId);

    List<OrderItem> findByOrder_IdIn(Collection<Long> orderIds);

    void deleteByOrder_Id(Long orderId);

    /** История продаж товара клиенту (новые первыми, без отменённых заказов). Берите первую запись через Pageable. */
    @Query("select i from OrderItem i where i.order.client.id = :clientId and i.product.id = :productId "
            + "and i.order.status <> com.profitability.domain.enums.OrderStatus.CANCELLED "
            + "order by i.order.orderDate desc, i.id desc")
    List<OrderItem> findClientProductHistory(@Param("clientId") Long clientId,
                                             @Param("productId") Long productId, Pageable pageable);

    /** История продаж товара всем клиентам. */
    @Query("select i from OrderItem i where i.product.id = :productId "
            + "and i.order.status <> com.profitability.domain.enums.OrderStatus.CANCELLED "
            + "order by i.order.orderDate desc, i.id desc")
    List<OrderItem> findProductHistory(@Param("productId") Long productId, Pageable pageable);
}
