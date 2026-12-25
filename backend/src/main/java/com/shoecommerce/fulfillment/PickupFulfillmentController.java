package com.shoecommerce.fulfillment;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import com.shoecommerce.identity.SessionPrincipal;

@RestController
public class PickupFulfillmentController {
    private final PickupFulfillmentService fulfillments;

    public PickupFulfillmentController(PickupFulfillmentService fulfillments) { this.fulfillments = fulfillments; }

    @PostMapping("/api/v1/orders/{orderId}/pickup-fulfillment")
    @ResponseStatus(HttpStatus.CREATED)
    PickupFulfillmentService.PickupFulfillmentView create(@AuthenticationPrincipal SessionPrincipal actor,
            @PathVariable UUID orderId) {
        return fulfillments.create(actor, orderId);
    }

    @PostMapping({"/api/v1/pickup-fulfillments/{fulfillmentId}/start-picking",
            "/api/v1/fulfillments/{fulfillmentId}/accept"})
    PickupFulfillmentService.PickupFulfillmentView startPicking(
            @AuthenticationPrincipal SessionPrincipal actor, @PathVariable UUID fulfillmentId) {
        return fulfillments.startPicking(actor, fulfillmentId);
    }

    @PostMapping({"/api/v1/pickup-fulfillments/{fulfillmentId}/prepare",
            "/api/v1/fulfillments/{fulfillmentId}/ready"})
    PickupFulfillmentService.PickupFulfillmentView prepare(
            @AuthenticationPrincipal SessionPrincipal actor, @PathVariable UUID fulfillmentId) {
        return fulfillments.prepare(actor, fulfillmentId);
    }

    @PostMapping("/api/v1/pickup-fulfillments/{fulfillmentId}/handover")
    PickupFulfillmentService.PickupFulfillmentView handover(
            @AuthenticationPrincipal SessionPrincipal actor, @PathVariable UUID fulfillmentId,
            @RequestHeader(name = "Idempotency-Key", required = false) String key) {
        return fulfillments.handover(actor, fulfillmentId, key);
    }

    @PostMapping("/api/v1/fulfillments/{fulfillmentId}/dispatch")
    PickupFulfillmentService.PickupFulfillmentView dispatch(
            @AuthenticationPrincipal SessionPrincipal actor, @PathVariable UUID fulfillmentId,
            @RequestHeader(name = "Idempotency-Key", required = false) String key) {
        return fulfillments.dispatch(actor, fulfillmentId, key);
    }

    record CashReceipt(@jakarta.validation.constraints.NotNull UUID shiftId,
            @jakarta.validation.constraints.NotNull @jakarta.validation.constraints.Positive
            @jakarta.validation.constraints.Digits(integer = 19, fraction = 0)
            @jakarta.validation.constraints.Max(Long.MAX_VALUE) java.math.BigDecimal amount) { }

    @PostMapping("/api/v1/fulfillments/{fulfillmentId}/collect-cash")
    PickupFulfillmentService.PickupFulfillmentView collectCash(
            @AuthenticationPrincipal SessionPrincipal actor, @PathVariable UUID fulfillmentId,
            @RequestHeader("Idempotency-Key") String key, @jakarta.validation.Valid @RequestBody CashReceipt receipt) {
        return fulfillments.collectCash(actor, fulfillmentId, key, receipt.shiftId(), receipt.amount().longValueExact());
    }

    @PostMapping("/api/v1/fulfillments/{fulfillmentId}/refuse-cod")
    PickupFulfillmentService.PickupFulfillmentView refuseCod(
            @AuthenticationPrincipal SessionPrincipal actor, @PathVariable UUID fulfillmentId,
            @RequestHeader("Idempotency-Key") String key) {
        return fulfillments.refuseCod(actor, fulfillmentId, key);
    }

    @PostMapping("/api/v1/fulfillments/{fulfillmentId}/delivered")
    PickupFulfillmentService.PickupFulfillmentView delivered(
            @AuthenticationPrincipal SessionPrincipal actor, @PathVariable UUID fulfillmentId,
            @RequestHeader(name = "Idempotency-Key", required = false) String key) {
        return fulfillments.deliver(actor, fulfillmentId, key);
    }
}
