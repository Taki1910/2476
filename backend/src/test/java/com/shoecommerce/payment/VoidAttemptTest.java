package com.shoecommerce.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class VoidAttemptTest {
    private static final Instant NOW = Instant.parse("2026-12-11T04:00:00Z");

    @Test
    void claimedRefundCannotBeClaimedAgainBeforeOrAfterAnOutcome() {
        var attempt = partialRefund();
        assertThat(attempt.reversalType()).isEqualTo(VoidProvider.ReversalType.PARTIAL);
        assertThat(attempt.claimDispatch(NOW)).isTrue();
        assertThat(attempt.claimDispatch(NOW.plusSeconds(1))).isFalse();

        attempt.record(new VoidProvider.Result(VoidProvider.Outcome.UNKNOWN, null, null, null, null, null));
        assertThat(attempt.claimDispatch(NOW.plusSeconds(2))).isFalse();
        attempt.applyRecorded(NOW.plusSeconds(2));
        assertThat(attempt.claimDispatch(NOW.plusSeconds(3))).isFalse();
        assertThat(attempt.status()).isEqualTo("UNKNOWN");
    }

    @Test
    void attemptWithRecordedEvidenceCannotBeClaimed() {
        var attempt = partialRefund();
        attempt.record(new VoidProvider.Result(VoidProvider.Outcome.DEFINITIVE_FAILED, null, null, null, null, null));
        assertThat(attempt.claimDispatch(NOW)).isFalse();
        assertThat(attempt.hasPendingResult()).isTrue();
    }

    private static VoidAttempt partialRefund() {
        var operation = mock(VoidOperation.class);
        when(operation.requestedAmount()).thenReturn(BigDecimal.ONE);
        return VoidAttempt.create(operation, 1, UUID.randomUUID(), "return-key", NOW,
                VoidAttempt.CalculationVersion.SNAPSHOT_V2, VoidProvider.ReversalType.PARTIAL);
    }
}
