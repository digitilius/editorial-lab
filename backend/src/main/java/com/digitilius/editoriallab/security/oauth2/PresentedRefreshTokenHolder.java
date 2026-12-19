// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.security.oauth2;

import org.springframework.lang.Nullable;

/**
 * Holds the refresh token value presented on the current request thread between
 * {@link RefreshTokenReuseDetectingAuthorizationService#findByToken} and {@code save()}.
 */
final class PresentedRefreshTokenHolder {

    private final ThreadLocal<String> presentedRefreshToken = new ThreadLocal<>();

    void set(String token) {
        presentedRefreshToken.set(token);
    }

    @Nullable
    String get() {
        return presentedRefreshToken.get();
    }

    void remove() {
        presentedRefreshToken.remove();
    }
}