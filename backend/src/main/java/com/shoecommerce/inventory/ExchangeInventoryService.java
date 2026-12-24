package com.shoecommerce.inventory;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.shoecommerce.branch.Location;
import com.shoecommerce.catalog.ProductVariant;
import com.shoecommerce.platform.api.BusinessConflictException;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class ExchangeInventoryService {
    private final InventoryReservationRepository reservations;
    private final InventoryBalanceRepository balances;
    private final StockMovementRepository movements;
    private final Clock clock;

    ExchangeInventoryService(InventoryReservationRepository reservations, InventoryBalanceRepository balances,
            StockMovementRepository movements, Clock clock) {
        this.reservations = reservations;
        this.balances = balances;
        this.movements = movements;
        this.clock = clock;
    }

    public UUID reserve(UUID owner, ProductVariant target, Location location, long quantity, Instant now) {
        var balance = balances.findLockedByVariantAndLocation(target, location)
                .filter(row -> row.available() >= quantity)
                .orElseThrow(() -> new BusinessConflictException("INSUFFICIENT_INVENTORY", "Replacement stock is unavailable."));
        balance.reserve(quantity, now);
        return reservations.save(InventoryReservation.createExchange(owner, target, location, quantity,
                now, now.plus(Duration.ofDays(7)))).publicId();
    }

    public boolean release(UUID reservationId, UUID owner, UUID variant, Location location, long quantity,
            Instant now, boolean expired) {
        var hold = lockHold(reservationId, owner, variant, location, quantity);
        Instant checkedAt = expired ? clock.instant() : now;
        if (expired && !hold.dueForExpiry(checkedAt)) return false;
        lockBalance(hold, location).release(quantity, checkedAt);
        hold.releaseExchange(checkedAt, expired);
        return true;
    }

    public void verifyHeld(UUID reservationId, UUID owner, UUID variant, Location location, long quantity) {
        lockHold(reservationId, owner, variant, location, quantity);
    }

    public void issue(UUID reservationId, UUID owner, UUID variant, Location location, long quantity,
            UUID returnId, UUID itemId, UUID orderId, UUID actorId, Instant now) {
        var hold = lockHold(reservationId, owner, variant, location, quantity);
        var balance = lockBalance(hold, location);
        balance.consume(quantity, now);
        hold.consumeExchange(now);
        movements.save(StockMovement.exchangeIssue(returnId, itemId, orderId, actorId, hold, now));
    }

    private InventoryReservation lockHold(UUID reservationId, UUID owner, UUID variant, Location location, long quantity) {
        var hold = reservations.findLockedByPublicId(reservationId).orElseThrow(ExchangeInventoryService::unavailableHold);
        if (!hold.exchangeHeld() || !hold.ownerAccountPublicId().equals(owner) || !hold.variant().publicId().equals(variant)
                || !hold.location().publicId().equals(location.publicId()) || hold.quantity() != quantity) {
            throw unavailableHold();
        }
        return hold;
    }

    private InventoryBalance lockBalance(InventoryReservation hold, Location location) {
        return balances.findLockedByVariantAndLocation(hold.variant(), location).orElseThrow();
    }

    private static BusinessConflictException unavailableHold() {
        return new BusinessConflictException("EXCHANGE_NOT_ISSUABLE", "Replacement stock is no longer held for this exchange.");
    }
}
