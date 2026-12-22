// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.events;

import com.digitilius.editoriallab.service.MembershipService;
import com.digitilius.jmixsse.SseEvent;
import org.springframework.stereotype.Service;
import io.jmix.core.security.SystemAuthenticator;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

/**
 * Decides whether a user may receive an SSE journal event (off the request thread, by user id only).
 */
@Service("editlab_SseEventVisibilityService")
public class SseEventVisibilityService {

    private final ObjectMapper objectMapper;
    private final MembershipService membershipService;
    private final ArticleAccessByUserService articleAccessByUserService;
    private final SystemAuthenticator systemAuthenticator;

    public SseEventVisibilityService(ObjectMapper objectMapper,
                                     MembershipService membershipService,
                                     ArticleAccessByUserService articleAccessByUserService,
                                     SystemAuthenticator systemAuthenticator) {
        this.objectMapper = objectMapper;
        this.membershipService = membershipService;
        this.articleAccessByUserService = articleAccessByUserService;
        this.systemAuthenticator = systemAuthenticator;
    }

    public boolean isVisible(SseEvent event, UUID userId) {
        JsonNode payload;
        try {
            payload = objectMapper.readTree(event.payload());
        } catch (JacksonException e) {
            return false;
        }
        if ("chat.delta".equals(event.type()) || "chat.message".equals(event.type())) {
            return chatEventVisible(payload, userId);
        }
        if (!"article.changed".equals(event.type())
                && !"action.created".equals(event.type())
                && !"run.finished".equals(event.type())) {
            return false;
        }
        UUID officeId = parseUuid(payload, "officeId");
        UUID articleId = parseUuid(payload, "articleId");
        if (officeId == null || articleId == null) {
            return false;
        }
        // The add-on calls this on the publishing thread (after commit, under the publisher's authentication)
        // or on the stream request thread; decide as system so the result depends on userId only.
        return systemAuthenticator.withSystem(() -> membershipService.isActiveMember(userId, officeId)
                && articleAccessByUserService.canUserAccessArticle(userId, articleId));
    }

    private boolean chatEventVisible(JsonNode payload, UUID userId) {
        UUID initiatorUserId = parseUuid(payload, "initiatorUserId");
        if (initiatorUserId == null || !initiatorUserId.equals(userId)) {
            return false;
        }
        UUID officeId = parseUuid(payload, "officeId");
        UUID articleId = parseUuid(payload, "articleId");
        if (officeId == null || articleId == null) {
            return false;
        }
        return systemAuthenticator.withSystem(() -> membershipService.isActiveMember(userId, officeId)
                && articleAccessByUserService.canUserAccessArticle(userId, articleId));
    }

    private static UUID parseUuid(JsonNode payload, String field) {
        JsonNode node = payload.get(field);
        if (node == null || node.isNull() || !node.isString()) {
            return null;
        }
        String text = node.asString();
        if (text.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(text);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}