package com.shoecommerce.fulfillment;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import com.shoecommerce.identity.SessionPrincipal;
import com.shoecommerce.payment.VoidService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/api/v1/operations/fulfillments/{orderId}/returns")
class OperationsReturnController {
    private final ReturnRequestService returns;

    OperationsReturnController(ReturnRequestService returns) { this.returns = returns; }

    @GetMapping
    ReturnRequestService.ReturnPage list(@AuthenticationPrincipal SessionPrincipal actor, @PathVariable UUID orderId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) UUID focus) {
        return returns.listForLocation(actor, orderId, page, size, focus);
    }

    @GetMapping("/refunds")
    List<ReturnRequestService.RefundWork> refunds(@AuthenticationPrincipal SessionPrincipal actor, @PathVariable UUID orderId) {
        return returns.refundsForExecution(actor, orderId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ReturnRequestService.Created create(@AuthenticationPrincipal SessionPrincipal actor, @PathVariable UUID orderId,
            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody ReturnRequestPayload request) {
        return returns.createForLocation(actor, orderId, key, request.command());
    }

    @PostMapping("/{returnId}/approve")
    ReturnRequestService.ReturnState approve(@AuthenticationPrincipal SessionPrincipal actor, @PathVariable UUID orderId,
            @PathVariable UUID returnId, @RequestHeader("Idempotency-Key") String key) {
        return returns.approveRefundReturn(actor, orderId, returnId, key);
    }

    @PostMapping("/{returnId}/approve-exchange")
    ReturnRequestService.ReturnState approveExchange(@AuthenticationPrincipal SessionPrincipal actor, @PathVariable UUID orderId,
            @PathVariable UUID returnId, @RequestHeader("Idempotency-Key") String key) {
        return returns.approveSizeExchange(actor, orderId, returnId, key);
    }

    @PostMapping("/{returnId}/reject")
    ReturnRequestService.ReturnState reject(@AuthenticationPrincipal SessionPrincipal actor, @PathVariable UUID orderId,
            @PathVariable UUID returnId, @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody Rejection request) {
        return returns.reject(actor, orderId, returnId, key, request.reason());
    }

    @PostMapping("/{returnId}/cancel")
    ReturnRequestService.ReturnState cancel(@AuthenticationPrincipal SessionPrincipal actor, @PathVariable UUID orderId,
            @PathVariable UUID returnId, @RequestHeader("Idempotency-Key") String key) {
        return returns.cancelForLocation(actor, orderId, returnId, key);
    }

    @PostMapping("/{returnId}/receive")
    ReturnRequestService.ReturnState receive(@AuthenticationPrincipal SessionPrincipal actor, @PathVariable UUID orderId,
            @PathVariable UUID returnId, @RequestHeader("Idempotency-Key") String key) {
        return returns.receiveRefundReturn(actor, orderId, returnId, key);
    }

    @PostMapping("/{returnId}/receive-exchange")
    ReturnRequestService.ReturnState receiveExchange(@AuthenticationPrincipal SessionPrincipal actor, @PathVariable UUID orderId,
            @PathVariable UUID returnId, @RequestHeader("Idempotency-Key") String key) {
        return returns.receiveSizeExchange(actor, orderId, returnId, key);
    }

    @PostMapping("/{returnId}/inspect")
    InspectionResult inspect(@AuthenticationPrincipal SessionPrincipal actor, @PathVariable UUID orderId,
            @PathVariable UUID returnId, @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody ReturnRequestPayload.Inspection request) {
        return InspectionResult.from(returns.inspectRefundReturn(actor, orderId, returnId, key, request.lines()));
    }

    @PostMapping("/{returnId}/inspect-exchange")
    ReturnRequestService.ReturnState inspectExchange(@AuthenticationPrincipal SessionPrincipal actor, @PathVariable UUID orderId,
            @PathVariable UUID returnId, @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody ReturnRequestPayload.Inspection request) {
        return returns.inspectSizeExchange(actor, orderId, returnId, key, request.exchangeLine());
    }

    @PostMapping("/{returnId}/issue-exchange")
    ReturnRequestService.ReturnState issueExchange(@AuthenticationPrincipal SessionPrincipal actor, @PathVariable UUID orderId,
            @PathVariable UUID returnId, @RequestHeader("Idempotency-Key") String key) {
        return returns.issueSizeExchange(actor, orderId, returnId, key);
    }

    @PostMapping("/{returnId}/refund")
    RefundResult refund(@AuthenticationPrincipal SessionPrincipal actor, @PathVariable UUID orderId,
            @PathVariable UUID returnId, @RequestHeader("Idempotency-Key") String key) {
        return RefundResult.from(returns.executeRefund(actor, orderId, returnId, key, false));
    }

    @PostMapping("/{returnId}/retry-refund")
    RefundResult retryRefund(@AuthenticationPrincipal SessionPrincipal actor, @PathVariable UUID orderId,
            @PathVariable UUID returnId, @RequestHeader("Idempotency-Key") String key) {
        return RefundResult.from(returns.executeRefund(actor, orderId, returnId, key, true));
    }

    record Rejection(@NotBlank @Size(max = 500) String reason) { }
    record InspectionResult(UUID returnId, String status, String approvedRefundAmount) {
        static InspectionResult from(ReturnRequestService.InspectionResult view) {
            return new InspectionResult(view.returnId(), view.status(), view.approvedAmount().toPlainString());
        }
    }
    record RefundResult(UUID operationId, UUID attemptId, String status, String amount, String currency) {
        static RefundResult from(VoidService.VoidView view) {
            return new RefundResult(view.id(), view.attemptId(), view.status(), view.amount().toPlainString(), view.currency());
        }
    }
}
