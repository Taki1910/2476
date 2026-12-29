package com.shoecommerce.fulfillment;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.shoecommerce.identity.SessionPrincipal;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/orders/{orderId}/returns")
class CustomerReturnController {
    private final ReturnRequestService returns;

    CustomerReturnController(ReturnRequestService returns) { this.returns = returns; }

    @GetMapping
    ReturnRequestService.ReturnPage list(@AuthenticationPrincipal SessionPrincipal actor, @PathVariable UUID orderId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) UUID focus) {
        return returns.listOwn(actor, orderId, page, size, focus);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ReturnRequestService.Created create(@AuthenticationPrincipal SessionPrincipal actor, @PathVariable UUID orderId,
            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody ReturnRequestPayload request) {
        return returns.createOwn(actor, orderId, key, request.command());
    }

    @PostMapping("/{returnId}/cancel")
    ReturnRequestService.ReturnState cancel(@AuthenticationPrincipal SessionPrincipal actor, @PathVariable UUID orderId,
            @PathVariable UUID returnId, @RequestHeader("Idempotency-Key") String key) {
        return returns.cancelOwn(actor, orderId, returnId, key);
    }
}
