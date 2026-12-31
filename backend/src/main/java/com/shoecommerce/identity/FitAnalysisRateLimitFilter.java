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
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

final class FitAnalysisRateLimitFilter extends OncePerRequestFilter {
    static final PathPatternRequestMatcher REQUEST = PathPatternRequestMatcher.withDefaults()
            .matcher(HttpMethod.POST, "/api/v1/storefront/products/*/fit-analysis");
    private final LoginRateLimiter limiter;
    private final RestSecurityErrorWriter errors;

    FitAnalysisRateLimitFilter(Clock clock, RestSecurityErrorWriter errors) {
        Duration minute = Duration.ofMinutes(1);
        this.limiter = new LoginRateLimiter(clock, new LoginRateLimiter.Policy(10, minute, 10, minute, 8192));
        this.errors = errors;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !REQUEST.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var decision = limiter.acquire("fit-analysis", request.getRemoteAddr());
        if (decision.allowed()) {
            chain.doFilter(request, response);
            return;
        }
        response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(decision.retryAfterSeconds()));
        errors.write(response, HttpStatus.TOO_MANY_REQUESTS, "FIT_ANALYSIS_RATE_LIMITED",
                "Too many fit analysis requests. Try again shortly.");
    }
}
