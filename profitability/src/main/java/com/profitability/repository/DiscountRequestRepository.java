package com.profitability.repository;

import com.profitability.domain.DiscountRequest;
import com.profitability.domain.enums.RequestStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;

public interface DiscountRequestRepository
        extends JpaRepository<DiscountRequest, Long>, JpaSpecificationExecutor<DiscountRequest> {

    List<DiscountRequest> findByStatus(RequestStatus status);

    List<DiscountRequest> findByClient_Id(Long clientId);

    List<DiscountRequest> findByRequestedBy_Id(Long userId);

    boolean existsByClient_IdAndProduct_IdAndStatus(Long clientId, Long productId, RequestStatus status);
}
