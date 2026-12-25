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

final class RegistrationRateLimitFilter extends OncePerRequestFilter {
    static final PathPatternRequestMatcher REQUEST = PathPatternRequestMatcher.withDefaults()
            .matcher(HttpMethod.POST, "/api/v1/auth/register");
    private final LoginRateLimiter limiter;
    private final RestSecurityErrorWriter errors;

    RegistrationRateLimitFilter(Clock clock, RestSecurityErrorWriter errors) {
        Duration window = Duration.ofMinutes(15);
        this.limiter = new LoginRateLimiter(clock, new LoginRateLimiter.Policy(5, window, 5, window, 8192));
        this.errors = errors;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !REQUEST.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var decision = limiter.acquire("register", request.getRemoteAddr());
        if (decision.allowed()) {
            chain.doFilter(request, response);
            return;
        }
        response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(decision.retryAfterSeconds()));
        errors.write(response, HttpStatus.TOO_MANY_REQUESTS, "REGISTRATION_RATE_LIMITED",
                "Too many registration attempts. Try again later.");
    }
}
