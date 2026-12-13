// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.events;

import com.digitilius.editoriallab.security.CurrentUserService;
import com.digitilius.jmixsse.SseEvent;
import com.digitilius.jmixsse.SseHostSpi;
import com.digitilius.jmixsse.SseSubscriber;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

@Component("editlab_EditorialSseHostSpi")
public class EditorialSseHostSpi implements SseHostSpi {

    private final CurrentUserService currentUserService;
    private final AccessTokenSupport accessTokenSupport;
    private final SseEventVisibilityService visibilityService;

    public EditorialSseHostSpi(CurrentUserService currentUserService,
                               AccessTokenSupport accessTokenSupport,
                               SseEventVisibilityService visibilityService) {
        this.currentUserService = currentUserService;
        this.accessTokenSupport = accessTokenSupport;
        this.visibilityService = visibilityService;
    }

    @Override
    public @Nullable SseSubscriber resolveSubscriber(HttpServletRequest request) {
        UUID userId = currentUserService.findUserId().orElse(null);
        if (userId == null) {
            return null;
        }
        Instant expiresAt = accessTokenSupport.findAccessTokenExpiresAt(request).orElse(null);
        return new SseSubscriber(userId.toString(), null, expiresAt, null);
    }

    @Override
    public boolean isVisible(SseEvent event, SseSubscriber subscriber) {
        try {
            return visibilityService.isVisible(event, UUID.fromString(subscriber.userId()));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}