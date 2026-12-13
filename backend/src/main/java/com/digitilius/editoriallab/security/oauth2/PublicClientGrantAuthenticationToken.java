// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.security.oauth2;

import org.springframework.security.authentication.AbstractAuthenticationToken;

import java.util.Collections;
import java.util.Map;

/**
 * Authentication request for a public client that authenticates with {@code client_id} only.
 * <p>
 * Spring Authorization Server recognises public clients only while exchanging an authorization code with
 * PKCE. The SPA also needs refresh token and revocation requests, which carry no PKCE verifier and no
 * secret. This token marks such requests so that they are handled by
 * {@link PublicClientGrantAuthenticationProvider} instead of the stock PKCE provider.
 */
public final class PublicClientGrantAuthenticationToken extends AbstractAuthenticationToken {

    public static final String REFRESH_TOKEN_ENDPOINT = "refresh_token";
    public static final String REVOCATION_ENDPOINT = "revocation";

    private final String clientId;

    private final String endpoint;

    private final Map<String, Object> parameters;

    public PublicClientGrantAuthenticationToken(String clientId, String endpoint, Map<String, Object> parameters) {
        super(Collections.emptyList());
        this.clientId = clientId;
        this.endpoint = endpoint;
        this.parameters = Map.copyOf(parameters);
    }

    public String getClientId() {
        return clientId;
    }

    public String getEndpoint() {
        return endpoint;
    }

    public Map<String, Object> getParameters() {
        return parameters;
    }

    @Override
    public Object getCredentials() {
        return null;
    }

    @Override
    public Object getPrincipal() {
        return clientId;
    }
}
