package com.shoecommerce.order;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import java.time.Instant;
import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

public interface CustomerOrderRepository extends JpaRepository<CustomerOrder, Long> {
    Optional<CustomerOrder> findByPublicId(UUID publicId);
    Optional<CustomerOrder> findByOwnerAccountPublicIdAndCheckoutIdempotencyKey(UUID ownerAccountPublicId, String checkoutIdempotencyKey);
    Slice<CustomerOrder> findByOwnerAccountPublicIdOrderByCreatedAtDesc(UUID ownerAccountPublicId, Pageable pageable);

    @Query("select distinct o from CustomerOrder o left join fetch o.items where o.publicId in :publicIds")
    List<CustomerOrder> findWithItemsByPublicIdIn(@Param("publicIds") Collection<UUID> publicIds);
    boolean existsByPriceQuotePublicId(UUID priceQuotePublicId);
    boolean existsByCartQuotePublicId(UUID cartQuotePublicId);

    @Query(value = """
            SELECT COUNT(*) FROM commerce_order
            WHERE owner_account_public_id = :ownerId AND status = 'PENDING_PAYMENT'
              AND online_cash_method IS NOT NULL
            """, nativeQuery = true)
    long countPendingCash(@Param("ownerId") UUID ownerId);

    @Query(value = """
            SELECT o.public_id FROM commerce_order o
            WHERE o.owner_account_public_id = :ownerId AND o.status = 'PENDING_PAYMENT'
              AND o.online_cash_method = 'PAY_AT_PICKUP'
              AND EXISTS (SELECT 1 FROM commerce_order_item i
                JOIN inventory_reservation r ON r.public_id = i.reservation_public_id
                WHERE i.order_id = o.id AND r.status = 'ADOPTED' AND r.expires_at <= :now)
            ORDER BY o.id
            """, nativeQuery = true)
    List<UUID> findExpiredPickupIds(@Param("ownerId") UUID ownerId, @Param("now") Instant now);

    @Query(value = """
            SELECT orders.public_id
            FROM commerce_order orders WITH (READPAST)
            WHERE orders.status = 'PENDING_PAYMENT'
              AND (orders.price_quote_public_id IS NOT NULL OR orders.cart_quote_public_id IS NOT NULL)
              AND EXISTS (SELECT 1 FROM commerce_order_item items WITH (READPAST)
                JOIN inventory_reservation reservations WITH (READPAST) ON reservations.public_id = items.reservation_public_id
                WHERE items.order_id = orders.id AND items.variant_public_id IN (:variantIds)
                  AND reservations.status = 'ADOPTED' AND reservations.expires_at <= :now)
            ORDER BY orders.id
            """, nativeQuery = true)
    List<UUID> findExpiredCheckoutOrderIds(@Param("variantIds") List<UUID> variantIds, @Param("now") Instant now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select orders from CustomerOrder orders where orders.publicId = :publicId")
    Optional<CustomerOrder> findLockedByPublicId(@Param("publicId") UUID publicId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select orders from CustomerOrder orders where orders.id = :id")
    Optional<CustomerOrder> findLockedById(@Param("id") Long id);
}
