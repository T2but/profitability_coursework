package com.profitability.repository;

import com.profitability.domain.Order;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

public interface OrderRepository extends JpaRepository<Order, Long>, JpaSpecificationExecutor<Order> {

    List<Order> findByClient_Id(Long clientId);

    List<Order> findByClient_IdAndOrderDateBetween(Long clientId, LocalDate from, LocalDate to);

    List<Order> findByOrderDateBetween(LocalDate from, LocalDate to);

    boolean existsByExternalId(String externalId);

    List<Order> findByExternalIdIn(Collection<String> externalIds);
}
