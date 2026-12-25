package com.shoecommerce.payment;

import com.shoecommerce.platform.api.SqlServerContentionClassifier;

final class PaymentEvidenceWrite {
    private PaymentEvidenceWrite() { }

    static void record(Runnable write) {
        try {
            write.run();
        } catch (RuntimeException failure) {
            if (!SqlServerContentionClassifier.isRetryable(failure)) throw failure;
            // Only the verified evidence write is retried. The provider call and business application are outside it.
            write.run();
        }
    }
}
