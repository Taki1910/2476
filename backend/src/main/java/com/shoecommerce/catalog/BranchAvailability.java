package com.shoecommerce.catalog;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.UUID;

public record BranchAvailability(UUID branchId, String name, boolean available, String opensAt, String closesAt,
        boolean openNow, Preparation preparationMinutes) {
    public record Preparation(int min, int max) { }

    private static final Preparation WINDOW = new Preparation(30, 60);

    static BranchAvailability at(UUID id, String name, boolean available, LocalTime opens, LocalTime closes,
            Instant instant) {
        LocalTime now = LocalTime.ofInstant(instant, ZoneId.of("Asia/Ho_Chi_Minh"));
        boolean open = !now.isBefore(opens) && now.isBefore(closes);
        boolean canPrepare = available && open && Duration.between(now, closes).toMinutes() >= WINDOW.max();
        return new BranchAvailability(id, name, available, opens.toString(), closes.toString(), open,
                canPrepare ? WINDOW : null);
    }
}
