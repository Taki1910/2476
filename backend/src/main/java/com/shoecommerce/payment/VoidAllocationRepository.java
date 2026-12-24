package com.shoecommerce.payment;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

interface VoidAllocationRepository extends JpaRepository<VoidAllocation, Long> {
    List<VoidAllocation> findAllByAttempt(VoidAttempt attempt);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select allocation from VoidAllocation allocation where allocation.attempt = :attempt order by allocation.id")
    List<VoidAllocation> findLockedByAttempt(@Param("attempt") VoidAttempt attempt);

    @Query(value = """
            SELECT COALESCE(SUM(amount),0) FROM payment_reversal_component_effect
            WHERE component_type=:type
            AND ((:type='ORDER_ITEM' AND component_public_id=:componentId)
                 OR (:type='SHIPPING' AND shipping_order_public_id=:componentId))
            """, nativeQuery = true)
    BigDecimal usedCapacity(@Param("type") String type, @Param("componentId") UUID componentId);

    @Query(value = """
            SELECT COALESCE(SUM(e.amount),0) FROM payment_reversal_component_effect e
            JOIN payment p ON p.id = e.payment_id WHERE p.public_id = :paymentId
            """, nativeQuery = true)
    BigDecimal usedPaymentCapacity(@Param("paymentId") UUID paymentId);
}
