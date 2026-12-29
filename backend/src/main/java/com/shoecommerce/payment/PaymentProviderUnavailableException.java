package com.shoecommerce.payment;

import com.shoecommerce.platform.api.ApiProblemException;
import org.springframework.http.HttpStatus;

public final class PaymentProviderUnavailableException extends ApiProblemException {
    public PaymentProviderUnavailableException(String internalReason) {
        super("Payment provider is unavailable");
    }

    @Override
    public HttpStatus status() {
        return HttpStatus.SERVICE_UNAVAILABLE;
    }

    @Override
    public String code() {
        return "PAYMENT_PROVIDER_UNAVAILABLE";
    }

    @Override
    public String publicDetail() {
        return "Payment provider is temporarily unavailable. Check the current payment status before trying again.";
    }

    @Override
    public boolean logError() {
        return true;
    }

    @Override
    public String logMessage() {
        return "Payment provider unavailable";
    }
}
