package com.shoecommerce.identity;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

class FitAnalysisRateLimitFilterTest {
    private final FitAnalysisRateLimitFilter filter = new FitAnalysisRateLimitFilter(
            Clock.fixed(Instant.parse("2026-12-29T07:00:00Z"), ZoneOffset.UTC),
            new RestSecurityErrorWriter(JsonMapper.builder().build()));

    @Test
    void limitsFitAnalysisPerAddressAndReturnsRetryAfter() throws Exception {
        String path = "/api/v1/storefront/products/" + UUID.randomUUID() + "/fit-analysis";
        for (int i = 0; i < 10; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", path);
            req.setRemoteAddr("198.51.100.20");
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(req, res, new MockFilterChain());
            assertThat(res.getStatus()).isEqualTo(HttpStatus.OK.value());
        }

        MockHttpServletRequest blocked = new MockHttpServletRequest("POST", path);
        blocked.setRemoteAddr("198.51.100.20");
        MockHttpServletResponse res = new MockHttpServletResponse();
        filter.doFilter(blocked, res, new MockFilterChain());

        assertThat(res.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS.value());
        assertThat(res.getHeader(HttpHeaders.RETRY_AFTER)).isNotBlank();
        assertThat(res.getContentAsString()).contains("FIT_ANALYSIS_RATE_LIMITED");
    }

    @Test
    void ignoresNonMatchingRoutes() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/storefront/products");
        req.setRemoteAddr("198.51.100.21");
        MockHttpServletResponse res = new MockHttpServletResponse();
        filter.doFilter(req, res, new MockFilterChain());
        assertThat(res.getStatus()).isEqualTo(HttpStatus.OK.value());
    }
}
