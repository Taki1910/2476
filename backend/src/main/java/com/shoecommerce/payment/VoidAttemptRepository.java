package com.shoecommerce.payment;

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

interface VoidAttemptRepository extends JpaRepository<VoidAttempt, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<VoidAttempt> findLockedByPublicId(UUID publicId);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<VoidAttempt> findLockedByPublicIdAndOperation(UUID publicId, VoidOperation operation);
    Optional<VoidAttempt> findFirstByOperationOrderByGenerationDesc(VoidOperation operation);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<VoidAttempt> findLockedByOperationInOrderById(List<VoidOperation> operations);
    List<VoidAttempt> findByOperationInOrderById(List<VoidOperation> operations);
    boolean existsByOperationAndIdempotencyKey(VoidOperation operation, String idempotencyKey);
    boolean existsByProviderTransactionNoAndPublicIdNot(String providerTransactionNo, UUID publicId);

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    @Query(value = """
            SELECT COUNT(*) FROM payment_void_attempt attempts
            JOIN payment_void_operation operations ON operations.id = attempts.void_operation_id
            WHERE attempts.actor_account_public_id = :actorId AND attempts.idempotency_key = :key
                AND (operations.order_public_id <> :orderId OR operations.operation_kind <> 'VOID')
            """, nativeQuery = true)
    int countConflictingVoidKeys(@Param("actorId") UUID actorId, @Param("key") String key, @Param("orderId") UUID orderId);

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    @Query(value = """
            SELECT COUNT(*) FROM payment_void_attempt attempts
            JOIN payment_void_operation operations ON operations.id = attempts.void_operation_id
            WHERE attempts.actor_account_public_id = :actorId AND attempts.idempotency_key = :key
                AND (operations.order_public_id <> :orderId OR operations.operation_kind <> 'REFUND'
                    OR operations.return_request_public_id <> :returnId
                    OR (:retry = 1 AND attempts.generation = 1) OR (:retry = 0 AND attempts.generation > 1))
            """, nativeQuery = true)
    int countConflictingRefundKeys(@Param("actorId") UUID actorId, @Param("key") String key,
            @Param("orderId") UUID orderId, @Param("returnId") UUID returnId, @Param("retry") int retry);

    Optional<VoidAttempt> findByActorAccountPublicIdAndIdempotencyKey(UUID actorAccountPublicId, String idempotencyKey);
}
