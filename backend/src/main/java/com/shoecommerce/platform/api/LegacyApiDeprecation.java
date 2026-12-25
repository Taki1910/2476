package com.shoecommerce.platform.api;

import java.time.Instant;

import jakarta.servlet.http.HttpServletResponse;

public final class LegacyApiDeprecation {
    private static final String EFFECTIVE = "@" + Instant.parse("2026-12-08T00:00:00Z").getEpochSecond();

    private LegacyApiDeprecation() { }

    public static void mark(HttpServletResponse response, String successor) {
        response.setHeader("Deprecation", EFFECTIVE);
        response.addHeader("Link", "<" + successor + ">; rel=\"successor-version\"");
    }
}
