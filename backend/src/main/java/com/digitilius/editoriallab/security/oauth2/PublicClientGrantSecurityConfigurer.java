// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.security.oauth2;

import org.springframework.security.config.annotation.SecurityConfigurer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.config.annotation.web.configurers.oauth2.server.authorization.OAuth2AuthorizationServerConfigurer;
import org.springframework.security.web.DefaultSecurityFilterChain;

/**
 * Adds {@code client_id}-only authentication for the refresh token grant and token revocation to the
 * authorization server filter chain.
 * <p>
 * The custom converter is registered before the stock converters, and the custom provider is added to
 * the chain authentication manager. The provider handles a dedicated authentication token type, so it
 * cannot shadow the stock public client provider used for the PKCE code exchange.
 */
public final class PublicClientGrantSecurityConfigurer
        implements SecurityConfigurer<DefaultSecurityFilterChain, HttpSecurity> {

    private final RegisteredClientRepository registeredClientRepository;

    public PublicClientGrantSecurityConfigurer(RegisteredClientRepository registeredClientRepository) {
        this.registeredClientRepository = registeredClientRepository;
    }

    @Override
    public void init(HttpSecurity http) {
        OAuth2AuthorizationServerConfigurer authorizationServer =
                http.getConfigurer(OAuth2AuthorizationServerConfigurer.class);
        if (authorizationServer == null) {
            throw new IllegalStateException("OAuth2AuthorizationServerConfigurer is not registered");
        }

        authorizationServer.clientAuthentication(clientAuthentication ->
                clientAuthentication.authenticationConverters(converters ->
                        converters.add(0, new PublicClientGrantAuthenticationConverter())));

        http.authenticationProvider(
                new PublicClientGrantAuthenticationProvider(this.registeredClientRepository));
    }

    @Override
    public void configure(HttpSecurity http) {
        // The converter and provider are registered in init().
    }
}
