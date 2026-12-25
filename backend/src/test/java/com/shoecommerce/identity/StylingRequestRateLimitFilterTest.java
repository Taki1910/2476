package com.shoecommerce.identity;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import tools.jackson.databind.json.JsonMapper;

class StylingRequestRateLimitFilterTest {
    private final StylingRequestRateLimitFilter filter = new StylingRequestRateLimitFilter(
            Clock.fixed(Instant.EPOCH, ZoneOffset.UTC), new RestSecurityErrorWriter(JsonMapper.builder().build()));

    @Test
    void onlyPassesRawImageTypesAndLimitsEachPeerAcrossProducts() throws Exception {
        assertThat(post("192.0.2.2", "first", "application/json").getStatus()).isEqualTo(415);
        for (int attempt = 0; attempt < 5; attempt++) {
            assertThat(post("192.0.2.2", "first", "image/png").getStatus()).isEqualTo(200);
        }
        var blocked = post("192.0.2.2", "second", "image/jpeg");
        assertThat(blocked.getStatus()).isEqualTo(429);
        assertThat(blocked.getHeader("Retry-After")).isEqualTo("60");
        assertThat(blocked.getContentAsString()).contains("STYLING_RATE_LIMITED");
        assertThat(post("192.0.2.3", "second", "image/jpeg").getStatus()).isEqualTo(200);
    }

    @Test
    void capsCombinedRequestsToTheApplication() throws Exception {
        for (int attempt = 1; attempt <= 30; attempt++) {
            assertThat(post("192.0.2." + attempt, "first", "image/jpeg").getStatus()).isEqualTo(200);
        }
        assertThat(post("192.0.2.31", "first", "image/jpeg").getStatus()).isEqualTo(429);
    }

    private MockHttpServletResponse post(String source, String product, String mediaType) throws Exception {
        var request = new MockHttpServletRequest("POST", "/api/v1/storefront/products/" + product + "/styling-check");
        request.setRemoteAddr(source);
        request.setContentType(mediaType);
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }
}
