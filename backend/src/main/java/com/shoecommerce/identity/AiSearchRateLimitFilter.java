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

/**
 * Giới hạn tần suất gọi 2 API tìm kiếm AI công khai (visual search & semantic search)
 * nhằm tránh lạm dụng quota Gemini API và bảo vệ hệ thống.
 */
final class AiSearchRateLimitFilter extends OncePerRequestFilter {
    static final PathPatternRequestMatcher IMAGE_REQUEST = PathPatternRequestMatcher.withDefaults()
            .matcher(HttpMethod.POST, "/api/v1/search/image");
    static final PathPatternRequestMatcher SEMANTIC_REQUEST = PathPatternRequestMatcher.withDefaults()
            .matcher(HttpMethod.GET, "/api/v1/search/semantic");

    private final LoginRateLimiter perAddress;
    private final LoginRateLimiter global;
    private final RestSecurityErrorWriter errors;

    AiSearchRateLimitFilter(Clock clock, RestSecurityErrorWriter errors) {
        Duration minute = Duration.ofMinutes(1);
        perAddress = new LoginRateLimiter(clock, new LoginRateLimiter.Policy(10, minute, 10, minute, 8192));
        global = new LoginRateLimiter(clock, new LoginRateLimiter.Policy(60, minute, 60, minute, 2));
        this.errors = errors;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !IMAGE_REQUEST.matches(request) && !SEMANTIC_REQUEST.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var decision = perAddress.acquire("ai-search", request.getRemoteAddr());
        if (decision.allowed()) {
            decision = global.acquire("ai-search", "global");
        }
        if (decision.allowed()) {
            chain.doFilter(request, response);
            return;
        }
        response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(decision.retryAfterSeconds()));
        errors.write(response, HttpStatus.TOO_MANY_REQUESTS, "AI_SEARCH_RATE_LIMITED",
                "Too many AI search requests. Try again shortly.");
    }
}
