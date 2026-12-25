package com.shoecommerce.payment;

import java.time.Instant;

public interface VoidProvider {
    Result reverse(Request request);

    default void validatePreconditions() { }

    record Request(String requestReference, String originalMerchantReference,
            String originalProviderTransactionNo, Instant originalPaidAt,
            long amountVnd, Instant requestedAt, VoidOperation.Kind operationKind, ReversalType reversalType) {
        public Request(String requestReference, String originalMerchantReference, String originalProviderTransactionNo,
                Instant originalPaidAt, long amountVnd, Instant requestedAt) {
            this(requestReference, originalMerchantReference, originalProviderTransactionNo, originalPaidAt,
                    amountVnd, requestedAt, VoidOperation.Kind.VOID, ReversalType.FULL);
        }
    }

    enum ReversalType {
        FULL("02"), PARTIAL("03");

        private final String vnpCode;

        ReversalType(String vnpCode) { this.vnpCode = vnpCode; }

        String vnpCode() { return vnpCode; }
    }

    record Result(Outcome outcome, String responseId, String responseCode,
            String transactionStatus, String providerTransactionNo, String evidenceHash) { }

    enum Outcome { SUCCEEDED, DEFINITIVE_FAILED, UNKNOWN, REVIEW_REQUIRED }
}
