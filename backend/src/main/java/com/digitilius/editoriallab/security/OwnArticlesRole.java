// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.security;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.Event;
import com.digitilius.editoriallab.entity.Export;
import com.digitilius.editoriallab.entity.Media;
import com.digitilius.editoriallab.entity.Anchor;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.Discussion;
import com.digitilius.editoriallab.entity.SourceDocument;
import com.digitilius.editoriallab.entity.ChatMessage;
import com.digitilius.editoriallab.entity.EditorialMemory;
import com.digitilius.editoriallab.entity.Source;
import com.digitilius.editoriallab.entity.TextVersion;
import io.jmix.security.model.RowLevelBiPredicate;
import io.jmix.security.model.RowLevelPolicyAction;
import io.jmix.security.role.annotation.JpqlRowLevelPolicy;
import io.jmix.security.role.annotation.PredicateRowLevelPolicy;
import io.jmix.security.role.annotation.RowLevelRole;
import org.springframework.context.ApplicationContext;

/**
 * Row-level role that limits articles and related rows to office editors and the author or current
 * assignee of each article. Combined with {@link IsolationRole} through AND by Jmix.
 */
@RowLevelRole(name = "Own articles", code = OwnArticlesRole.CODE)
public interface OwnArticlesRole {

    String CODE = "own-articles";

    String EDITOR_EXISTS =
            "exists (select 1 from editlab_Membership own_editor_m "
                    + "where own_editor_m.office = {E}.office "
                    + "and own_editor_m.user.id = :current_user_id "
                    + "and own_editor_m.active = true "
                    + "and own_editor_m.role = 'editor')";

    String AUTHOR_EXISTS =
            "exists (select 1 from editlab_Membership own_author_m "
                    + "where own_author_m = {E}.author "
                    + "and own_author_m.user.id = :current_user_id "
                    + "and own_author_m.active = true)";

    String ASSIGNEE_EXISTS =
            "exists (select 1 from editlab_Membership own_assignee_m "
                    + "where own_assignee_m = {E}.currentAssignee "
                    + "and own_assignee_m.user.id = :current_user_id "
                    + "and own_assignee_m.active = true)";

    String ARTICLE_READ_WHERE = "(" + EDITOR_EXISTS + " or " + AUTHOR_EXISTS + " or " + ASSIGNEE_EXISTS + ")";

    String EVENT_ARTICLE_READ =
            "(exists (select 1 from editlab_Membership own_editor_m "
                    + "where own_editor_m.office = {E}.article.office "
                    + "and own_editor_m.user.id = :current_user_id "
                    + "and own_editor_m.active = true "
                    + "and own_editor_m.role = 'editor') "
                    + "or exists (select 1 from editlab_Membership own_author_m "
                    + "where own_author_m = {E}.article.author "
                    + "and own_author_m.user.id = :current_user_id "
                    + "and own_author_m.active = true) "
                    + "or exists (select 1 from editlab_Membership own_assignee_m "
                    + "where own_assignee_m = {E}.article.currentAssignee "
                    + "and own_assignee_m.user.id = :current_user_id "
                    + "and own_assignee_m.active = true))";

    String EVENT_READ_WHERE = "({E}.article is null or " + EVENT_ARTICLE_READ + ")";

    String TEXT_VERSION_READ_WHERE =
            "exists (select 1 from editlab_Article own_art "
                    + "where own_art = {E}.article "
                    + "and (exists (select 1 from editlab_Membership own_editor_m "
                    + "where own_editor_m.office = own_art.office "
                    + "and own_editor_m.user.id = :current_user_id "
                    + "and own_editor_m.active = true "
                    + "and own_editor_m.role = 'editor') "
                    + "or exists (select 1 from editlab_Membership own_author_m "
                    + "where own_author_m = own_art.author "
                    + "and own_author_m.user.id = :current_user_id "
                    + "and own_author_m.active = true) "
                    + "or exists (select 1 from editlab_Membership own_assignee_m "
                    + "where own_assignee_m = own_art.currentAssignee "
                    + "and own_assignee_m.user.id = :current_user_id "
                    + "and own_assignee_m.active = true)))";

    String FINDING_CHILD_READ_WHERE =
            "exists (select 1 from editlab_Article own_art "
                    + "where own_art = {E}.finding.article "
                    + "and (exists (select 1 from editlab_Membership own_editor_m "
                    + "where own_editor_m.office = own_art.office "
                    + "and own_editor_m.user.id = :current_user_id "
                    + "and own_editor_m.active = true "
                    + "and own_editor_m.role = 'editor') "
                    + "or exists (select 1 from editlab_Membership own_author_m "
                    + "where own_author_m = own_art.author "
                    + "and own_author_m.user.id = :current_user_id "
                    + "and own_author_m.active = true) "
                    + "or exists (select 1 from editlab_Membership own_assignee_m "
                    + "where own_assignee_m = own_art.currentAssignee "
                    + "and own_assignee_m.user.id = :current_user_id "
                    + "and own_assignee_m.active = true)))";

    String MEMORY_ARTICLE_SCOPE_READ =
            "exists (select 1 from editlab_Finding own_f join own_f.article own_art "
                    + "where own_f = {E}.sourceFinding "
                    + "and (exists (select 1 from editlab_Membership own_editor_m "
                    + "where own_editor_m.office = own_art.office "
                    + "and own_editor_m.user.id = :current_user_id "
                    + "and own_editor_m.active = true "
                    + "and own_editor_m.role = 'editor') "
                    + "or exists (select 1 from editlab_Membership own_author_m "
                    + "where own_author_m = own_art.author "
                    + "and own_author_m.user.id = :current_user_id "
                    + "and own_author_m.active = true) "
                    + "or exists (select 1 from editlab_Membership own_assignee_m "
                    + "where own_assignee_m = own_art.currentAssignee "
                    + "and own_assignee_m.user.id = :current_user_id "
                    + "and own_assignee_m.active = true)))";

    String MEMORY_READ_WHERE =
            "({E}.scope = 'office' or ({E}.scope = 'article' and " + MEMORY_ARTICLE_SCOPE_READ + "))";

    @JpqlRowLevelPolicy(entityClass = Article.class, where = ARTICLE_READ_WHERE)
    void articleRead();

    /** Export files follow the visibility of the article of their text version. */
    String EXPORT_READ_WHERE =
            "exists (select 1 from editlab_Article own_art "
                    + "where own_art = {E}.textVersion.article "
                    + "and (exists (select 1 from editlab_Membership own_editor_m "
                    + "where own_editor_m.office = own_art.office "
                    + "and own_editor_m.user.id = :current_user_id "
                    + "and own_editor_m.active = true "
                    + "and own_editor_m.role = 'editor') "
                    + "or exists (select 1 from editlab_Membership own_author_m "
                    + "where own_author_m = own_art.author "
                    + "and own_author_m.user.id = :current_user_id "
                    + "and own_author_m.active = true) "
                    + "or exists (select 1 from editlab_Membership own_assignee_m "
                    + "where own_assignee_m = own_art.currentAssignee "
                    + "and own_assignee_m.user.id = :current_user_id "
                    + "and own_assignee_m.active = true)))";

    @JpqlRowLevelPolicy(entityClass = TextVersion.class, where = TEXT_VERSION_READ_WHERE)

    @JpqlRowLevelPolicy(entityClass = Export.class, where = EXPORT_READ_WHERE)
    void exportRead();
    void textVersionRead();

    /** Check runs follow the visibility of their article, like text versions. */
    @JpqlRowLevelPolicy(entityClass = CheckRun.class, where = TEXT_VERSION_READ_WHERE)
    void checkRunRead();

    /** Findings follow the visibility of their article, like check runs. */
    @JpqlRowLevelPolicy(entityClass = Finding.class, where = TEXT_VERSION_READ_WHERE)
    void findingRead();

    @JpqlRowLevelPolicy(entityClass = Anchor.class, where = FINDING_CHILD_READ_WHERE)
    void anchorRead();

    @JpqlRowLevelPolicy(entityClass = Source.class, where = FINDING_CHILD_READ_WHERE)
    void sourceRead();

    @JpqlRowLevelPolicy(entityClass = Discussion.class, where = TEXT_VERSION_READ_WHERE)
    void discussionRead();

    @JpqlRowLevelPolicy(entityClass = SourceDocument.class, where = TEXT_VERSION_READ_WHERE)
    void sourceDocumentRead();

    @JpqlRowLevelPolicy(entityClass = ChatMessage.class, where = TEXT_VERSION_READ_WHERE)
    void chatMessageRead();

    @JpqlRowLevelPolicy(entityClass = EditorialMemory.class, where = MEMORY_READ_WHERE)
    void editorialMemoryRead();

    @PredicateRowLevelPolicy(entityClass = EditorialMemory.class,
            actions = {RowLevelPolicyAction.CREATE})
    default RowLevelBiPredicate<EditorialMemory, ApplicationContext> editorialMemoryCreate() {
        return (memory, applicationContext) -> applicationContext.getBean(OwnArticlesGuard.class)
                .canCreateEditorialMemory(memory);
    }

    /** Images follow the visibility of their article, like text versions. */
    @JpqlRowLevelPolicy(entityClass = Media.class, where = TEXT_VERSION_READ_WHERE)
    void mediaRead();

    @JpqlRowLevelPolicy(entityClass = Event.class, where = EVENT_READ_WHERE)
    void eventRead();

    @PredicateRowLevelPolicy(entityClass = Article.class,
            actions = {RowLevelPolicyAction.CREATE})
    default RowLevelBiPredicate<Article, ApplicationContext> articleCreate() {
        return (article, applicationContext) -> applicationContext.getBean(OwnArticlesGuard.class)
                .canCreateArticle(article);
    }

    @PredicateRowLevelPolicy(entityClass = Article.class,
            actions = {RowLevelPolicyAction.UPDATE, RowLevelPolicyAction.DELETE})
    default RowLevelBiPredicate<Article, ApplicationContext> articleUpdateDelete() {
        return (article, applicationContext) -> applicationContext.getBean(OwnArticlesGuard.class)
                .canAccessArticle(article);
    }

    @PredicateRowLevelPolicy(entityClass = TextVersion.class,
            actions = {RowLevelPolicyAction.CREATE})
    default RowLevelBiPredicate<TextVersion, ApplicationContext> textVersionCreate() {
        return (version, applicationContext) -> applicationContext.getBean(OwnArticlesGuard.class)
                .canCreateTextVersion(version);
    }

    @PredicateRowLevelPolicy(entityClass = TextVersion.class,
            actions = {RowLevelPolicyAction.UPDATE, RowLevelPolicyAction.DELETE})
    default RowLevelBiPredicate<TextVersion, ApplicationContext> textVersionUpdateDelete() {
        return (version, applicationContext) -> applicationContext.getBean(OwnArticlesGuard.class)
                .canAccessTextVersion(version);
    }

    @PredicateRowLevelPolicy(entityClass = Event.class,
            actions = {RowLevelPolicyAction.CREATE})
    default RowLevelBiPredicate<Event, ApplicationContext> eventCreate() {
        return (event, applicationContext) -> applicationContext.getBean(OwnArticlesGuard.class)
                .canCreateEvent(event);
    }

    @PredicateRowLevelPolicy(entityClass = Event.class,
            actions = {RowLevelPolicyAction.UPDATE, RowLevelPolicyAction.DELETE})
    default RowLevelBiPredicate<Event, ApplicationContext> eventUpdateDelete() {
        return (event, applicationContext) -> false;
    }
}