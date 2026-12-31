package com.shoecommerce.identity;

import java.util.Map;
import java.time.Clock;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
public class SecurityConfiguration {

    @Bean
    LoginRateLimiter loginRateLimiter(Clock clock,
            @Value("${security.login-rate-limit.pair-limit}") int pairLimit,
            @Value("${security.login-rate-limit.pair-window}") Duration pairWindow,
            @Value("${security.login-rate-limit.source-limit}") int sourceLimit,
            @Value("${security.login-rate-limit.source-window}") Duration sourceWindow,
            @Value("${security.login-rate-limit.max-buckets}") int maxBuckets) {
        return new LoginRateLimiter(clock, new LoginRateLimiter.Policy(pairLimit, pairWindow, sourceLimit, sourceWindow, maxBuckets));
    }

    @Bean
    PasswordEncoder passwordEncoder(@Value("${security.password.bcrypt-strength:10}") int strength) {
        return new DelegatingPasswordEncoder(
                "bcrypt",
                Map.of("bcrypt", new BCryptPasswordEncoder(strength)));
    }

    @Bean
    FilterRegistrationBean<CurrentAuthorityFilter> currentAuthorityFilterRegistration(CurrentAuthorityFilter filter) {
        FilterRegistrationBean<CurrentAuthorityFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            CurrentAuthorityFilter currentAuthorityFilter,
            LoginRateLimiter loginRateLimiter,
            RestSecurityErrorWriter errorWriter,
            ObjectMapper objectMapper, Clock clock,
            @Value("${server.servlet.session.cookie.secure:true}") boolean sessionCookieSecure) throws Exception {
        CookieCsrfTokenRepository csrfRepository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        csrfRepository.setCookieCustomizer(cookie -> cookie.sameSite("Lax").secure(sessionCookieSecure));
        CsrfTokenRequestAttributeHandler csrfHandler = new CsrfTokenRequestAttributeHandler();

        http
                .csrf(csrf -> csrf
                        .csrfTokenRepository(csrfRepository)
                        .csrfTokenRequestHandler(csrfHandler)
                        .ignoringRequestMatchers("/api/v1/payments/vnpay/ipn"))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers("/api/v1/auth/csrf", "/api/v1/auth/login", "/api/v1/auth/register",
                                "/api/v1/payments/vnpay/ipn", "/api/v1/payments/vnpay/return", "/error").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/storefront/products", "/api/v1/storefront/products/**", "/api/v1/storefront/discovery", "/api/v1/storefront/hero",
                                "/api/v1/storefront/shipping-benefits", "/api/v1/storefront/promotions", "/api/v1/storefront/promotions/**",
                                "/api/v1/storefront/homepage", "/api/v1/reference/provinces", "/api/v1/reference/provinces/*/districts",
                                "/api/v1/reference/provinces/*/districts/*/wards").permitAll()
                        .requestMatchers("/api/v1/auth/me", "/api/v1/auth/logout").authenticated()
                        .requestMatchers(ShippingEstimateRateLimitFilter.REQUEST, StylingRequestRateLimitFilter.REQUEST,
                                FitAnalysisRateLimitFilter.REQUEST,
                                AiSearchRateLimitFilter.IMAGE_REQUEST,
                                AiSearchRateLimitFilter.SEMANTIC_REQUEST).permitAll()
                        .anyRequest().authenticated())
                .formLogin(form -> form
                        .loginProcessingUrl("/api/v1/auth/login")
                        .successHandler((request, response, authentication) -> {
                            SessionPrincipal principal = (SessionPrincipal) authentication.getPrincipal();
                            response.setStatus(HttpStatus.OK.value());
                            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                            objectMapper.writeValue(
                                    response.getOutputStream(),
                                    AuthController.CurrentAccountResponse.from(principal));
                        })
                        .failureHandler((request, response, exception) -> errorWriter.write(
                                response,
                                HttpStatus.UNAUTHORIZED,
                                "AUTHENTICATION_FAILED",
                                "Authentication failed.")))
                .logout(logout -> logout
                        .logoutUrl("/api/v1/auth/logout")
                        .invalidateHttpSession(true)
                        .clearAuthentication(true)
                        .deleteCookies("JSESSIONID", "XSRF-TOKEN")
                        .logoutSuccessHandler((request, response, authentication) ->
                                response.setStatus(HttpStatus.NO_CONTENT.value())))
                .sessionManagement(session -> session
                        .sessionFixation(fixation -> fixation.changeSessionId()))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, exception) -> errorWriter.write(
                                response,
                                HttpStatus.UNAUTHORIZED,
                                "AUTHENTICATION_REQUIRED",
                                "Authentication is required."))
                        .accessDeniedHandler((request, response, exception) -> errorWriter.write(
                                response,
                                HttpStatus.FORBIDDEN,
                                "ACCESS_DENIED",
                                "The authenticated account is not authorized for this action.")))
                .addFilterAfter(currentAuthorityFilter, SecurityContextHolderFilter.class)
                .addFilterBefore(new RegistrationRateLimitFilter(clock, errorWriter), CsrfFilter.class)
                .addFilterBefore(new ShippingEstimateRateLimitFilter(clock, errorWriter), CsrfFilter.class)
                .addFilterAfter(new StylingRequestRateLimitFilter(clock, errorWriter), CsrfFilter.class)
                .addFilterAfter(new FitAnalysisRateLimitFilter(clock, errorWriter), CsrfFilter.class)
                .addFilterAfter(new AiSearchRateLimitFilter(clock, errorWriter), CsrfFilter.class)
                .addFilterBefore(new LoginRateLimitFilter(loginRateLimiter, errorWriter), UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }
}
