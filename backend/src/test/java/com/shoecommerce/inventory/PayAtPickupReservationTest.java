package com.shoecommerce.inventory;

import java.time.Instant;
import java.util.UUID;

import com.shoecommerce.branch.Location;
import com.shoecommerce.catalog.ProductVariant;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.*;

class PayAtPickupReservationTest {
    @Test void expiresExactlyOnceAtTwentyFourHours() {
        Instant start = Instant.parse("2026-12-12T16:59:59.123456Z");
        Instant deadline = Instant.parse("2026-12-13T16:59:59.123456Z");
        var hold = InventoryReservation.createPayAtPickup(UUID.randomUUID(), new ProductVariant() {},
                new Location() {}, 2, start);
        hold.adopt(start);
        assertThat(hold.expiresAt()).isEqualTo(deadline);
        assertThatIllegalStateException().isThrownBy(() -> hold.expire(deadline.minusNanos(1000)));
        assertThat(hold.adopted()).isTrue();
        hold.expire(deadline);
        assertThat(hold.expiredAt()).isEqualTo(deadline);
        assertThatIllegalStateException().isThrownBy(() -> hold.expire(deadline));
        assertThatIllegalStateException().isThrownBy(() -> hold.commit(deadline));
    }
}
