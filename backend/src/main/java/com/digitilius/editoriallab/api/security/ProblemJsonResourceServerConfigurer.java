// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.security;

import jakarta.servlet.DispatcherType;
import org.springframework.security.config.annotation.SecurityConfigurer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.DefaultSecurityFilterChain;
import tools.jackson.databind.ObjectMapper;

/**
 * Registers {@link ProblemAuthenticationEntryPoint} on the Jmix resource server filter chain.
 */
public final class ProblemJsonResourceServerConfigurer
        implements SecurityConfigurer<DefaultSecurityFilterChain, HttpSecurity> {

    private final ObjectMapper objectMapper;

    public ProblemJsonResourceServerConfigurer(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void init(HttpSecurity http) {
        // No initialization required.
    }

    @Override
    public void configure(HttpSecurity http) {
        try {
            ProblemAuthenticationEntryPoint entryPoint = new ProblemAuthenticationEntryPoint(objectMapper);
            http.exceptionHandling(exceptions -> exceptions.authenticationEntryPoint(entryPoint));
            http.oauth2ResourceServer(oauth2 -> oauth2.authenticationEntryPoint(entryPoint));
            http.authorizeHttpRequests(authorize -> authorize
                    .dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR).permitAll());
        } catch (Exception exception) {
            throw new IllegalStateException("Failed to configure API authentication entry point", exception);
        }
    }
}