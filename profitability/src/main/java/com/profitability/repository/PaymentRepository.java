package com.profitability.repository;

import com.profitability.domain.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Collection;
import java.util.List;

public interface PaymentRepository extends JpaRepository<Payment, Long>, JpaSpecificationExecutor<Payment> {

    List<Payment> findByOrder_Id(Long orderId);

    List<Payment> findByOrder_IdIn(Collection<Long> orderIds);

    List<Payment> findByPaidDateIsNull();
}
