package com.shoecommerce.platform.api;

import org.springframework.http.HttpStatus;

public abstract class ApiProblemException extends RuntimeException {
    protected ApiProblemException(String message) {
        super(message);
    }

    protected ApiProblemException(String message, Throwable cause) {
        super(message, cause);
    }

    public abstract HttpStatus status();

    public abstract String code();

    public String publicDetail() {
        return getMessage();
    }

    public boolean logError() {
        return false;
    }

    public String logMessage() {
        return null;
    }

    public Long retryAfterSeconds() {
        return null;
    }
}
