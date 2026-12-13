// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Test-only protected endpoint under {@code /api/**}, which the Jmix resource server protects with
 * opaque Bearer tokens. It exposes the authenticated principal and authorities so the authorization
 * server test can verify role propagation.
 */
@RestController
public class ApiTestEndpoint {

    @GetMapping("/api/test/principal")
    public Map<String, Object> principal(Authentication authentication) {
        List<String> authorities = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .sorted()
                .toList();
        return Map.of(
                "username", authentication.getName(),
                "authorities", authorities
        );
    }
}
