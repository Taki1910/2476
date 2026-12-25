package com.shoecommerce.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RegistrationRateLimitFilterTest {

    @Test
    void limitsSixthRegistrationAttemptFromSameIpWhileAllowingDifferentIp() throws Exception {
        Clock clock = Clock.fixed(Instant.parse("2026-06-01T10:00:00Z"), ZoneOffset.UTC);
        RestSecurityErrorWriter errorWriter = mock(RestSecurityErrorWriter.class);
        RegistrationRateLimitFilter filter = new RegistrationRateLimitFilter(clock, errorWriter);
        FilterChain chain = mock(FilterChain.class);

        for (int i = 0; i < 5; i++) {
            MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/auth/register");
            request.setRemoteAddr("203.0.113.10");
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(request, response, chain);
        }
        verify(chain, times(5)).doFilter(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());

        MockHttpServletRequest blockedRequest = new MockHttpServletRequest("POST", "/api/v1/auth/register");
        blockedRequest.setRemoteAddr("203.0.113.10");
        MockHttpServletResponse blockedResponse = new MockHttpServletResponse();
        filter.doFilter(blockedRequest, blockedResponse, chain);

        verify(chain, times(5)).doFilter(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        assertThat(blockedResponse.getHeader(HttpHeaders.RETRY_AFTER)).isNotBlank();
        verify(errorWriter).write(eq(blockedResponse), eq(HttpStatus.TOO_MANY_REQUESTS),
                eq("REGISTRATION_RATE_LIMITED"), anyString());

        MockHttpServletRequest otherIpRequest = new MockHttpServletRequest("POST", "/api/v1/auth/register");
        otherIpRequest.setRemoteAddr("203.0.113.11");
        MockHttpServletResponse otherIpResponse = new MockHttpServletResponse();
        filter.doFilter(otherIpRequest, otherIpResponse, chain);

        verify(chain, times(6)).doFilter(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }
}
