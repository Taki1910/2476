package com.shoecommerce.payment;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

public interface PaymentRepository extends JpaRepository<Payment, Long> {
    @Query("select payment from Payment payment where payment.order.publicId = :orderId")
    Optional<Payment> findByOrderId(@Param("orderId") UUID orderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select payment from Payment payment where payment.order.publicId = :orderId")
    Optional<Payment> findLockedByOrderId(@Param("orderId") UUID orderId);

    @Query(value = """
            SELECT COUNT(*) FROM payment_refund_evidence_conflict f JOIN payment p ON p.id = f.payment_id
            WHERE p.public_id = :paymentId AND f.resolved_at IS NULL
            """, nativeQuery = true)
    int countOpenReversalConflicts(@Param("paymentId") UUID paymentId);
}
