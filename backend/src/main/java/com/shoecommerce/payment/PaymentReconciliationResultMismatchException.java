package com.shoecommerce.payment;

import com.shoecommerce.platform.api.ApiProblemException;
import org.springframework.http.HttpStatus;

public final class PaymentReconciliationResultMismatchException extends ApiProblemException {
    public PaymentReconciliationResultMismatchException(String safeMessage) { super(safeMessage); }

    @Override
    public HttpStatus status() {
        return HttpStatus.CONFLICT;
    }

    @Override
    public String code() {
        return "PAYMENT_RECONCILIATION_RESULT_MISMATCH";
    }

    @Override
    public String publicDetail() {
        return "The VNPAY result could not be matched to this payment attempt.";
    }

    @Override
    public String logMessage() {
        return "Rejected mismatched VNPAY QueryDr evidence";
    }
}
