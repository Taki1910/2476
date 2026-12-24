package com.shoecommerce.payment;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.LockModeType;

interface VoidOperationRepository extends JpaRepository<VoidOperation, Long> {
    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    @Query(value = """
            SELECT COUNT(*) FROM payment_void_operation
            WHERE actor_account_public_id = :actorId AND idempotency_key = :key
                AND (order_public_id <> :orderId OR operation_kind <> 'VOID')
            """, nativeQuery = true)
    int countConflictingVoidKeys(@Param("actorId") UUID actorId, @Param("key") String key, @Param("orderId") UUID orderId);

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    @Query(value = """
            SELECT COUNT(*) FROM payment_void_operation
            WHERE actor_account_public_id = :actorId AND idempotency_key = :key
                AND (order_public_id <> :orderId OR operation_kind <> 'REFUND' OR return_request_public_id <> :returnId)
            """, nativeQuery = true)
    int countConflictingRefundKeys(@Param("actorId") UUID actorId, @Param("key") String key,
            @Param("orderId") UUID orderId, @Param("returnId") UUID returnId);

    Optional<VoidOperation> findByActorAccountPublicIdAndIdempotencyKey(UUID actorAccountPublicId, String idempotencyKey);
    Optional<VoidOperation> findByReturnRequestPublicId(UUID returnRequestPublicId);

    List<VoidOperation> findByOrderPublicIdOrderById(UUID orderPublicId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<VoidOperation> findLockedByPaymentOrderById(Payment payment);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<VoidOperation> findLockedByPublicId(UUID publicId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<VoidOperation> findLockedByPublicIdAndOrderPublicId(UUID publicId, UUID orderPublicId);

    Optional<VoidOperation> findByOrderPublicIdAndOperationKind(UUID orderPublicId, VoidOperation.Kind operationKind);

    List<VoidOperation> findByOrderPublicIdInAndOperationKind(Collection<UUID> orderPublicIds, VoidOperation.Kind operationKind);
}
