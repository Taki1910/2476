package com.shoecommerce.merchandising;

import com.shoecommerce.merchandising.MerchandisingAssistant.ProviderFailureCategory;
import com.shoecommerce.platform.api.ApiProblemException;
import org.springframework.http.HttpStatus;

public final class MerchandisingAssistantUnavailableException extends ApiProblemException {
    private final ProviderFailureCategory category;

    public MerchandisingAssistantUnavailableException(ProviderFailureCategory category, Throwable cause) {
        super("Merchandising assistant unavailable", cause);
        this.category = category;
    }

    public ProviderFailureCategory category() { return category; }

    @Override
    public HttpStatus status() {
        return HttpStatus.SERVICE_UNAVAILABLE;
    }

    @Override
    public String code() {
        return switch (category) {
            case DISABLED -> "MERCHANDISING_AI_DISABLED";
            case NOT_CONFIGURED -> "MERCHANDISING_AI_NOT_CONFIGURED";
            case TIMEOUT -> "MERCHANDISING_AI_TIMEOUT";
            case RATE_LIMITED -> "MERCHANDISING_AI_RATE_LIMITED";
            case REFUSED -> "MERCHANDISING_AI_REFUSED";
            case MALFORMED_OUTPUT -> "MERCHANDISING_AI_INVALID_OUTPUT";
            case UNAVAILABLE -> "MERCHANDISING_AI_UNAVAILABLE";
        };
    }

    @Override
    public String publicDetail() {
        return "Trợ lý nội dung hiện không khả dụng. Bạn vẫn có thể chỉnh sửa thủ công.";
    }

    @Override
    public String logMessage() {
        return "Merchandising assistant unavailable: " + category;
    }
}
