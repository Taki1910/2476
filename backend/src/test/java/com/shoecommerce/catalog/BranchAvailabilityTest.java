package com.shoecommerce.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalTime;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class BranchAvailabilityTest {
    @Test
    void preparationMustFitInsideVietnamOpeningHours() {
        assertThat(at("01:59:59", true).openNow()).isFalse();
        assertThat(at("02:00:00", true).preparationMinutes()).isEqualTo(new BranchAvailability.Preparation(30, 60));
        assertThat(at("13:00:00", true).preparationMinutes()).isNotNull();
        assertThat(at("13:00:00", false).preparationMinutes()).isNull();
        assertThat(at("13:00:01", true).openNow()).isTrue();
        assertThat(at("13:00:01", true).preparationMinutes()).isNull();
        assertThat(at("14:00:00", true).openNow()).isFalse();
        assertThat(at("14:00:00", true).preparationMinutes()).isNull();
    }

    private BranchAvailability at(String utc, boolean available) {
        return BranchAvailability.at(UUID.randomUUID(), "Branch", available,
                LocalTime.of(9, 0), LocalTime.of(21, 0), Instant.parse("2026-12-13T" + utc + "Z"));
    }
}
