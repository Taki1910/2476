package com.shoecommerce.payment;

import java.util.Map;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import com.shoecommerce.identity.SessionPrincipal;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/api/v1/operations/fulfillments/{orderId}/reversal-review")
class ReversalConflictController {
    private final DetachedRefundEvidenceService detached;
    private final ReversalConflictResolutionService conflicts;
    private final RefundReconciliationService refunds;

    ReversalConflictController(DetachedRefundEvidenceService detached, ReversalConflictResolutionService conflicts,
            RefundReconciliationService refunds) {
        this.detached = detached;
        this.conflicts = conflicts;
        this.refunds = refunds;
    }

    @GetMapping
    ReversalConflictResolutionService.Review review(@AuthenticationPrincipal SessionPrincipal actor, @PathVariable UUID orderId) {
        return conflicts.review(actor, orderId);
    }

    @PostMapping("/evidence")
    EvidenceResult observe(@AuthenticationPrincipal SessionPrincipal actor, @PathVariable UUID orderId,
            @Valid @RequestBody SignedEvidence request) {
        return new EvidenceResult(detached.observeForOrder(actor, orderId, request.signedResponse()));
    }

    @PostMapping("/resolve")
    ResolutionResult resolve(@AuthenticationPrincipal SessionPrincipal actor, @PathVariable UUID orderId,
            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody Selections request) {
        return new ResolutionResult(conflicts.resolve(actor, orderId, key, request.evidenceByAttempt()));
    }

    @PostMapping("/cancel-undispatched")
    RefundReconciliationService.Resolution cancelUndispatched(@AuthenticationPrincipal SessionPrincipal actor,
            @PathVariable UUID orderId, @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody AttemptRef request) {
        return refunds.cancelUndispatched(orderId, request.returnId(), request.operationId(), request.attemptId(), actor, key);
    }

    record SignedEvidence(@NotBlank @Size(max = 8192) String signedResponse) { }
    record Selections(@NotNull Map<@NotNull UUID, @NotNull @Pattern(regexp = "[0-9A-Fa-f]{64}") String> evidenceByAttempt) { }
    record AttemptRef(@NotNull UUID returnId, @NotNull UUID operationId, @NotNull UUID attemptId) { }
    record EvidenceResult(DetachedRefundEvidenceService.Disposition disposition) { }
    record ResolutionResult(UUID resolutionId) { }
}
