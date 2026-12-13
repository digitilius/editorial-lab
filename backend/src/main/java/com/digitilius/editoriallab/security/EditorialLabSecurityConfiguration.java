// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.security;

import io.jmix.core.JmixSecurityFilterChainOrder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Complements the standard security configurations that come from Jmix modules (security-flowui, authserver).
 * <p>
 * Custom endpoints are secured by defining {@link SecurityFilterChain} beans here. A custom chain must be applied
 * first, so it is ordered with {@link JmixSecurityFilterChainOrder#CUSTOM}, which is guaranteed to be smaller
 * than any other filter chain order from Jmix.
 *
 * @see io.jmix.securityflowui.security.FlowuiVaadinWebSecurity
 */
@Configuration
public class EditorialLabSecurityConfiguration {

    /**
     * Public endpoints: the sample {@code /public/**} area, signed file URLs ({@code /files/**}, protected by
     * their HMAC signature, see {@code SignedFileController}) and the actuator health probe
     * ({@code /actuator/health}, used by container health checks).
     */
    @Bean
    @Order(JmixSecurityFilterChainOrder.CUSTOM)
    SecurityFilterChain publicFilterChain(HttpSecurity http) throws Exception {
        http.securityMatcher(
                        "/public/**",
                        "/files/**",
                        "/actuator/health",
                        "/actuator/health/**",
                        "/v3/api-docs",
                        "/v3/api-docs/**")
                .authorizeHttpRequests(authorize ->
                        authorize.anyRequest().permitAll()
                );

        return http.build();
    }

    /**
     * Engine webhooks ({@code POST /engine/webhooks}): no user authentication, no session and no CSRF token;
     * the controller accepts only requests with a valid HMAC signature of the body (see
     * {@code WebhookSignatureVerifier}).
     */
    @Bean
    @Order(JmixSecurityFilterChainOrder.CUSTOM)
    SecurityFilterChain engineWebhookFilterChain(HttpSecurity http) throws Exception {
        http.securityMatcher("/engine/webhooks")
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authorize -> authorize.anyRequest().permitAll());
        return http.build();
    }
}
