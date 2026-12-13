// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.security;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.service.MembershipService;
import io.jmix.core.security.CurrentAuthentication;
import org.springframework.lang.Nullable;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * In-memory checks for the {@link OwnArticlesRole} row-level write policies.
 */
@Component("editlab_OwnArticlesGuard")
public class OwnArticlesGuard {

    private final CurrentAuthentication currentAuthentication;
    private final MembershipService membershipService;

    public OwnArticlesGuard(CurrentAuthentication currentAuthentication,
                            MembershipService membershipService) {
        this.currentAuthentication = currentAuthentication;
        this.membershipService = membershipService;
    }

    /**
     * Returns {@code true} when the current user may read the article under {@code own-articles}:
     * office editor, author, or current assignee.
     */
    public boolean canAccessArticle(@Nullable Article article) {
        if (article == null) {
            return false;
        }
        UUID userId = currentUserId();
        if (userId == null) {
            return false;
        }
        EditorialOffice office = article.getOffice();
        if (office == null || office.getId() == null) {
            return false;
        }
        if (membershipService.findRole(userId, office.getId()).orElse(null) == MembershipRole.EDITOR) {
            return true;
        }
        return isUserOfMembership(userId, article.getAuthor())
                || isUserOfMembership(userId, article.getCurrentAssignee());
    }

    /**
     * Returns {@code true} when the current user may create the article: author membership belongs to
     * them, or they are an active editor in the office.
     */
    public boolean canCreateArticle(@Nullable Article article) {
        if (article == null) {
            return false;
        }
        UUID userId = currentUserId();
        if (userId == null) {
            return false;
        }
        EditorialOffice office = article.getOffice();
        if (office == null || office.getId() == null) {
            return false;
        }
        if (membershipService.findRole(userId, office.getId()).orElse(null) == MembershipRole.EDITOR) {
            return true;
        }
        return isUserOfMembership(userId, article.getAuthor());
    }

    public boolean canAccessTextVersion(@Nullable TextVersion version) {
        return version != null && canAccessArticle(version.getArticle());
    }

    public boolean canCreateTextVersion(@Nullable TextVersion version) {
        return canAccessTextVersion(version);
    }

    @Nullable
    private UUID currentUserId() {
        UserDetails userDetails = currentAuthentication.getUser();
        if (!(userDetails instanceof User user) || user.getId() == null) {
            return null;
        }
        return user.getId();
    }

    private static boolean isUserOfMembership(UUID userId, @Nullable Membership membership) {
        if (membership == null || membership.getUser() == null || membership.getUser().getId() == null) {
            return false;
        }
        return userId.equals(membership.getUser().getId());
    }
}