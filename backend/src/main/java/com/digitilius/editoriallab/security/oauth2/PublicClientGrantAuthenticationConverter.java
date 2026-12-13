// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.security.oauth2;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.oauth2.core.endpoint.PkceParameterNames;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientAuthenticationToken;
import org.springframework.security.web.authentication.AuthenticationConverter;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Extracts a {@code client_id}-only authentication request for the refresh token grant and for token
 * revocation.
 * <p>
 * The stock {@code PublicClientAuthenticationConverter} only handles authorization code exchange with
 * PKCE. Refresh and revocation requests have neither a code nor a code verifier, so this converter
 * recognises them before the stock converters run. A code exchange without {@code code_verifier} keeps
 * the stock public client token so that the stock provider rejects it with {@code invalid_grant}
 * instead of failing with a server error.
 */
public final class PublicClientGrantAuthenticationConverter implements AuthenticationConverter {

    private static final String REVOCATION_ENDPOINT_PATH = "/oauth2/revoke";

    @Override
    public Authentication convert(HttpServletRequest request) {
        if (!"POST".equals(request.getMethod())) {
            return null;
        }

        // Requests with a client credential belong to the stock confidential client converters.
        if (request.getHeader(HttpHeaders.AUTHORIZATION) != null
                || request.getParameterValues(OAuth2ParameterNames.CLIENT_SECRET) != null
                || request.getParameterValues(OAuth2ParameterNames.CLIENT_ASSERTION) != null) {
            return null;
        }

        String clientId = singleParameter(request, OAuth2ParameterNames.CLIENT_ID);
        if (!StringUtils.hasText(clientId)) {
            return null;
        }

        String grantType = singleParameter(request, OAuth2ParameterNames.GRANT_TYPE);

        if (AuthorizationGrantType.REFRESH_TOKEN.getValue().equals(grantType)) {
            return new PublicClientGrantAuthenticationToken(clientId,
                    PublicClientGrantAuthenticationToken.REFRESH_TOKEN_ENDPOINT, parameters(request));
        }

        if (AuthorizationGrantType.AUTHORIZATION_CODE.getValue().equals(grantType)
                && StringUtils.hasText(singleParameter(request, OAuth2ParameterNames.CODE))
                && !StringUtils.hasText(singleParameter(request, PkceParameterNames.CODE_VERIFIER))) {
            Map<String, Object> parameters = parameters(request);
            parameters.remove(OAuth2ParameterNames.CLIENT_ID);
            return new OAuth2ClientAuthenticationToken(clientId, ClientAuthenticationMethod.NONE, null, parameters);
        }

        if (isRevocationRequest(request)
                && StringUtils.hasText(singleParameter(request, OAuth2ParameterNames.TOKEN))) {
            return new PublicClientGrantAuthenticationToken(clientId,
                    PublicClientGrantAuthenticationToken.REVOCATION_ENDPOINT, parameters(request));
        }

        return null;
    }

    private static boolean isRevocationRequest(HttpServletRequest request) {
        return (request.getContextPath() + REVOCATION_ENDPOINT_PATH).equals(request.getRequestURI());
    }

    private static Map<String, Object> parameters(HttpServletRequest request) {
        Map<String, Object> parameters = new LinkedHashMap<>();
        request.getParameterMap().forEach((name, values) -> {
            if (values.length == 1) {
                parameters.put(name, values[0]);
            } else {
                parameters.put(name, values.clone());
            }
        });
        return parameters;
    }

    private static String singleParameter(HttpServletRequest request, String name) {
        String[] values = request.getParameterValues(name);
        if (values == null || values.length == 0) {
            return null;
        }
        if (values.length != 1) {
            throw new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_REQUEST);
        }
        return values[0];
    }
}
