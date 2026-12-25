// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.WorkAction;
import com.digitilius.editoriallab.entity.WorkActionStatus;
import com.digitilius.editoriallab.entity.WorkActionType;
import com.digitilius.editoriallab.entity.WorkSubjectType;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.FluentLoader;
import io.jmix.core.security.SystemAuthenticator;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
/**
 * "My actions" of a user across offices: open work actions assigned to one of the user's active
 * memberships, plus review actions waiting in the editor pool of offices where the user is an editor.
 * The query runs as system with explicit membership filters.
 */
@Service
public class MyActionsService {

    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;

    public MyActionsService(DataManager dataManager, SystemAuthenticator systemAuthenticator) {
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
    }

    /**
     * Open actions of the user, earliest article deadline first (no deadline last), then oldest first.
     * The caller checks that the user is a member of {@code officeId} when it is given.
     */
    public List<WorkAction> list(UUID userId,
                                 @Nullable UUID officeId,
                                 @Nullable WorkSubjectType subjectType,
                                 @Nullable ArticleState state,
                                 @Nullable LocalDate deadlineBefore) {
        return systemAuthenticator.withSystem(() -> {
            List<Membership> memberships = dataManager.load(Membership.class)
                    .query("select m from editlab_Membership m where m.user.id = :userId and m.active = true")
                    .parameter("userId", userId)
                    .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE).add("office", FetchPlan.BASE))
                    .list();
            List<UUID> membershipIds = new ArrayList<>();
            List<UUID> editorOffices = new ArrayList<>();
            for (Membership membership : memberships) {
                membershipIds.add(membership.getId());
                if (membership.getRole() == MembershipRole.EDITOR) {
                    editorOffices.add(membership.getOffice().getId());
                }
            }
            if (membershipIds.isEmpty()) {
                return List.<WorkAction>of();
            }
            if (editorOffices.isEmpty()) {
                editorOffices.add(new UUID(0, 0));
            }
            List<String> poolActionTypes = List.of(
                    WorkActionType.REVIEW.getId(),
                    WorkActionType.CLOSE_MEANING.getId(),
                    WorkActionType.RELEASE.getId(),
                    WorkActionType.PROOFREAD.getId(),
                    WorkActionType.DIGEST_SELECT.getId(),
                    WorkActionType.GLOSSARY_REVIEW.getId());
            StringBuilder jpql = new StringBuilder("""
                    select e from editlab_WorkAction e where e.status = :open
                    and (e.membership.id in :memberships
                         or (e.membership is null and e.actionType in :poolActionTypes and e.office.id in :editorOffices))""");
            if (officeId != null) {
                jpql.append(" and e.office.id = :office");
            }
            if (subjectType != null) {
                jpql.append(" and e.subjectType = :subjectType");
            }
            if (state != null) {
                jpql.append(" and e.subjectType = 'ARTICLE' and exists (select a from editlab_Article a "
                        + "where a.id = e.subjectId and a.state = :state)");
            }
            if (deadlineBefore != null) {
                jpql.append(" and e.subjectType = 'ARTICLE' and exists (select a from editlab_Article a "
                        + "where a.id = e.subjectId and a.deadline is not null and a.deadline <= :deadlineBefore)");
            }
            FluentLoader.ByQuery<WorkAction> query = dataManager.load(WorkAction.class)
                    .query(jpql.toString())
                    .parameter("open", WorkActionStatus.OPEN.getId())
                    .parameter("memberships", membershipIds)
                    .parameter("poolActionTypes", poolActionTypes)
                    .parameter("editorOffices", editorOffices);
            if (officeId != null) {
                query = query.parameter("office", officeId);
            }
            if (subjectType != null) {
                query = query.parameter("subjectType", subjectType.getId());
            }
            if (state != null) {
                query = query.parameter("state", state.getId());
            }
            if (deadlineBefore != null) {
                query = query.parameter("deadlineBefore", deadlineBefore);
            }
            List<WorkAction> actions = new ArrayList<>(query
                    .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE).add("office", FetchPlan.BASE))
                    .list());
            Map<UUID, LocalDate> deadlines = loadArticleDeadlines(actions);
            actions.sort(Comparator
                    .comparing((WorkAction a) -> {
                        if (a.getSubjectType() != WorkSubjectType.ARTICLE) {
                            return null;
                        }
                        return deadlines.get(a.getSubjectId());
                    }, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(WorkAction::getCreatedAt));
            return actions;
        });
    }

    private Map<UUID, LocalDate> loadArticleDeadlines(List<WorkAction> actions) {
        List<UUID> articleIds = actions.stream()
                .filter(a -> a.getSubjectType() == WorkSubjectType.ARTICLE)
                .map(WorkAction::getSubjectId)
                .distinct()
                .toList();
        if (articleIds.isEmpty()) {
            return Map.of();
        }
        List<Article> articles = dataManager.load(Article.class)
                .query("select a from editlab_Article a where a.id in :ids")
                .parameter("ids", articleIds)
                .list();
        Map<UUID, LocalDate> map = new HashMap<>();
        for (Article article : articles) {
            map.put(article.getId(), article.getDeadline());
        }
        return map;
    }
}
