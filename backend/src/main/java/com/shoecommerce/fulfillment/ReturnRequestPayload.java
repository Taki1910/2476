package com.shoecommerce.fulfillment;

import java.util.List;
import java.util.UUID;

import com.shoecommerce.platform.api.InvalidRequestException;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

record ReturnRequestPayload(@NotNull ReturnRequestService.Kind kind, @NotBlank @Size(max = 500) String reason,
        @NotNull @Size(min = 1, max = 50) List<@NotNull @Valid Item> items) {
    record Item(@NotNull UUID orderItemId, @Positive long quantity, UUID targetVariantId) { }

    ReturnRequestService.Create command() {
        return new ReturnRequestService.Create(kind, reason, items.stream().map(item -> new ReturnRequestService.Line(
                item.orderItemId(), item.quantity(), item.targetVariantId())).toList());
    }

    record Inspection(@NotNull @Size(min = 1, max = 50) List<@NotNull @Valid InspectionItem> items) {
        List<ReturnRequestService.InspectionLine> lines() { return items.stream().map(InspectionItem::line).toList(); }
        ReturnRequestService.InspectionLine exchangeLine() {
            if (items.size() != 1) throw new InvalidRequestException("INVALID_INSPECTION", "Inspect the one exchange item.");
            return items.getFirst().line();
        }
    }

    record InspectionItem(@NotNull UUID returnItemId, @NotNull @PositiveOrZero Long restock,
            @NotNull @PositiveOrZero Long damagedCustomer, @NotNull @PositiveOrZero Long damagedMerchant) {
        ReturnRequestService.InspectionLine line() {
            return new ReturnRequestService.InspectionLine(returnItemId, restock, damagedCustomer, damagedMerchant);
        }
    }
}
