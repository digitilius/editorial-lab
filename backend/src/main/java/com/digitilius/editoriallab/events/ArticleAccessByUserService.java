// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.events;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.security.OwnArticlesRole;
import com.digitilius.editoriallab.service.MembershipService;
import io.jmix.core.DataManager;
import io.jmix.core.security.SystemAuthenticator;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Article visibility by user id, matching {@link OwnArticlesRole} read rules without the request security context.
 */
@Service("editlab_ArticleAccessByUserService")
public class ArticleAccessByUserService {

    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;
    private final MembershipService membershipService;

    public ArticleAccessByUserService(DataManager dataManager,
                                      SystemAuthenticator systemAuthenticator,
                                      MembershipService membershipService) {
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
        this.membershipService = membershipService;
    }

    @Transactional(readOnly = true)
    public boolean canUserAccessArticle(UUID userId, UUID articleId) {
        return systemAuthenticator.withSystem(() -> {
            Article article = dataManager.load(Article.class)
                    .id(articleId)
                    .fetchPlan(fp -> fp.add("office")
                            .add("author", membership -> membership.add("active").add("user"))
                            .add("currentAssignee", membership -> membership.add("active").add("user")))
                    .optional()
                    .orElse(null);
            return canUserAccessArticle(userId, article);
        });
    }

    boolean canUserAccessArticle(UUID userId, @Nullable Article article) {
        if (article == null) {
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

    private static boolean isUserOfMembership(UUID userId, @Nullable Membership membership) {
        if (membership == null || !Boolean.TRUE.equals(membership.getActive())
                || membership.getUser() == null || membership.getUser().getId() == null) {
            return false;
        }
        return userId.equals(membership.getUser().getId());
    }
}