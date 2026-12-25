package com.shoecommerce.identity;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

final class StylingRequestRateLimitFilter extends OncePerRequestFilter {
    static final PathPatternRequestMatcher REQUEST = PathPatternRequestMatcher.withDefaults()
            .matcher(HttpMethod.POST, "/api/v1/storefront/products/*/styling-check");
    private final LoginRateLimiter perAddress;
    private final LoginRateLimiter global;
    private final RestSecurityErrorWriter errors;

    StylingRequestRateLimitFilter(Clock clock, RestSecurityErrorWriter errors) {
        Duration minute = Duration.ofMinutes(1);
        perAddress = new LoginRateLimiter(clock, new LoginRateLimiter.Policy(5, minute, 5, minute, 8192));
        global = new LoginRateLimiter(clock, new LoginRateLimiter.Policy(30, minute, 30, minute, 2));
        this.errors = errors;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !REQUEST.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!imageContentType(request.getContentType())) {
            errors.write(response, HttpStatus.UNSUPPORTED_MEDIA_TYPE, "STYLING_IMAGE_ONLY",
                    "Send a single PNG or JPEG as the request body.");
            return;
        }
        var decision = perAddress.acquire("styling", request.getRemoteAddr());
        if (decision.allowed()) decision = global.acquire("styling", "global");
        if (decision.allowed()) {
            chain.doFilter(request, response);
            return;
        }
        response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(decision.retryAfterSeconds()));
        errors.write(response, HttpStatus.TOO_MANY_REQUESTS, "STYLING_RATE_LIMITED",
                "Too many outfit photo requests. Try again shortly.");
    }

    private static boolean imageContentType(String header) {
        if (header == null || header.isBlank()) return false;
        try {
            var type = MediaType.parseMediaType(header);
            return MediaType.IMAGE_JPEG.equalsTypeAndSubtype(type) || MediaType.IMAGE_PNG.equalsTypeAndSubtype(type);
        } catch (InvalidMediaTypeException exception) {
            return false;
        }
    }
}
