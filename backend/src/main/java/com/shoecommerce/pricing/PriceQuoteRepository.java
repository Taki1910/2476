package com.shoecommerce.pricing;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface PriceQuoteRepository extends JpaRepository<PriceQuote, Long> {
    Optional<PriceQuote> findByPublicId(UUID publicId);

    @Query("select q.priceVersion.variant.publicId from PriceQuote q where q.publicId = :quoteId and q.ownerAccountId = :ownerId")
    Optional<UUID> findOwnedVariantId(@Param("quoteId") UUID quoteId, @Param("ownerId") long ownerId);
}
