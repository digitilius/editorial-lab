// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.security;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleProfile;
import com.digitilius.editoriallab.entity.Event;
import com.digitilius.editoriallab.entity.ModelConnection;
import com.digitilius.editoriallab.entity.UsageRecord;
import com.digitilius.editoriallab.entity.Export;
import com.digitilius.editoriallab.entity.Anchor;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.Discussion;
import com.digitilius.editoriallab.entity.SourceDocument;
import com.digitilius.editoriallab.entity.ChatMessage;
import com.digitilius.editoriallab.entity.EditorialMemory;
import com.digitilius.editoriallab.entity.Source;
import com.digitilius.editoriallab.entity.ArticlePublication;
import com.digitilius.editoriallab.entity.PublicationTarget;
import com.digitilius.editoriallab.entity.GlossaryDecision;
import com.digitilius.editoriallab.entity.ReleaseDecision;
import com.digitilius.editoriallab.entity.WorkAction;
import com.digitilius.editoriallab.entity.Import;
import com.digitilius.editoriallab.entity.Media;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.Digest;
import com.digitilius.editoriallab.entity.DigestItem;
import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.OfficeProcess;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.User;
import io.jmix.security.model.RowLevelBiPredicate;
import io.jmix.security.model.RowLevelPolicyAction;
import io.jmix.security.role.annotation.JpqlRowLevelPolicy;
import io.jmix.security.role.annotation.PredicateRowLevelPolicy;
import io.jmix.security.role.annotation.RowLevelRole;
import org.springframework.context.ApplicationContext;

/**
 * Row-level isolation role: a user sees and changes only the data of offices where they have an
 * active membership.
 * <p>
 * Read access is restricted by JPQL policies on the office-bound entities. The JPQL policy affects
 * the root of the loaded graph only; the step 1.2 entities have no collection attributes, so no
 * in-memory read predicate is needed.
 * <p>
 * Write access (create, update, delete) cannot be expressed as a JPQL policy in Jmix 3, so it is
 * restricted by in-memory predicates that check the current user's active membership in the office
 * of the entity.
 * <p>
 * {@code User} is not office-bound, so it gets a separate self-only write rule: a user restricted by
 * this role can update or delete only their own user record.
 */
@RowLevelRole(name = "Isolation", code = IsolationRole.CODE)
public interface IsolationRole {

    String CODE = "isolation";

    /**
     * The alias {@code iso_membership} is intentionally distinct from the aliases used by the
     * application queries (for example {@code m} in {@code MembershipService}) to avoid a clash
     * when the framework appends the join to a query.
     */
    String OFFICE_JOIN =
            "join editlab_Membership iso_membership on iso_membership.office = {E}.office";
    String ACTIVE_MEMBERSHIP_WHERE =
            "iso_membership.user.id = :current_user_id and iso_membership.active = true";

    @JpqlRowLevelPolicy(entityClass = EditorialOffice.class,
            join = "join editlab_Membership iso_membership on iso_membership.office = {E}",
            where = ACTIVE_MEMBERSHIP_WHERE)
    void editorialOfficeRead();

    @JpqlRowLevelPolicy(entityClass = Membership.class,
            join = OFFICE_JOIN,
            where = ACTIVE_MEMBERSHIP_WHERE)
    void membershipRead();

    @JpqlRowLevelPolicy(entityClass = OfficeSettings.class,
            join = OFFICE_JOIN,
            where = ACTIVE_MEMBERSHIP_WHERE)
    void officeSettingsRead();

    @JpqlRowLevelPolicy(entityClass = Dictionary.class,
            join = OFFICE_JOIN,
            where = ACTIVE_MEMBERSHIP_WHERE)
    void dictionaryRead();

    @JpqlRowLevelPolicy(entityClass = DictionaryEntry.class,
            join = OFFICE_JOIN,
            where = ACTIVE_MEMBERSHIP_WHERE)
    void dictionaryEntryRead();

    @JpqlRowLevelPolicy(entityClass = ArticleProfile.class,
            join = OFFICE_JOIN,
            where = ACTIVE_MEMBERSHIP_WHERE)
    void articleProfileRead();

    @JpqlRowLevelPolicy(entityClass = Article.class,
            join = OFFICE_JOIN,
            where = ACTIVE_MEMBERSHIP_WHERE)
    void articleRead();

    @JpqlRowLevelPolicy(entityClass = Digest.class,
            join = OFFICE_JOIN,
            where = ACTIVE_MEMBERSHIP_WHERE)
    void digestRead();

    @JpqlRowLevelPolicy(entityClass = DigestItem.class,
            where = "{E}.digest.office.id in (select iso_membership.office.id from editlab_Membership iso_membership "
                    + "where iso_membership.user.id = :current_user_id and iso_membership.active = true)")
    void digestItemRead();

    @JpqlRowLevelPolicy(entityClass = OfficeProcess.class,
            join = OFFICE_JOIN,
            where = ACTIVE_MEMBERSHIP_WHERE)
    void officeProcessRead();

    @JpqlRowLevelPolicy(entityClass = TextVersion.class,
            join = OFFICE_JOIN,
            where = ACTIVE_MEMBERSHIP_WHERE)
    void textVersionRead();

    @JpqlRowLevelPolicy(entityClass = Media.class,
            join = OFFICE_JOIN,
            where = ACTIVE_MEMBERSHIP_WHERE)
    void mediaRead();

    @JpqlRowLevelPolicy(entityClass = Import.class,
            join = OFFICE_JOIN,
            where = ACTIVE_MEMBERSHIP_WHERE)
    void importRead();

    @JpqlRowLevelPolicy(entityClass = Export.class,
            join = OFFICE_JOIN,
            where = ACTIVE_MEMBERSHIP_WHERE)
    void exportRead();

    @JpqlRowLevelPolicy(entityClass = WorkAction.class,
            join = OFFICE_JOIN,
            where = ACTIVE_MEMBERSHIP_WHERE)
    void workActionRead();

    @JpqlRowLevelPolicy(entityClass = ReleaseDecision.class,
            join = OFFICE_JOIN,
            where = ACTIVE_MEMBERSHIP_WHERE)
    void releaseDecisionRead();

    @JpqlRowLevelPolicy(entityClass = GlossaryDecision.class,
            join = OFFICE_JOIN,
            where = ACTIVE_MEMBERSHIP_WHERE)
    void glossaryDecisionRead();

    @JpqlRowLevelPolicy(entityClass = ArticlePublication.class,
            join = OFFICE_JOIN,
            where = ACTIVE_MEMBERSHIP_WHERE)
    void articlePublicationRead();

    @JpqlRowLevelPolicy(entityClass = PublicationTarget.class,
            join = OFFICE_JOIN,
            where = ACTIVE_MEMBERSHIP_WHERE)
    void publicationTargetRead();

    @JpqlRowLevelPolicy(entityClass = CheckRun.class,
            join = OFFICE_JOIN,
            where = ACTIVE_MEMBERSHIP_WHERE)
    void checkRunRead();

    @JpqlRowLevelPolicy(entityClass = Finding.class,
            join = OFFICE_JOIN,
            where = ACTIVE_MEMBERSHIP_WHERE)
    void findingRead();

    @JpqlRowLevelPolicy(entityClass = Anchor.class,
            join = OFFICE_JOIN,
            where = ACTIVE_MEMBERSHIP_WHERE)
    void anchorRead();

    @JpqlRowLevelPolicy(entityClass = Source.class,
            join = OFFICE_JOIN,
            where = ACTIVE_MEMBERSHIP_WHERE)
    void sourceRead();

    @JpqlRowLevelPolicy(entityClass = Discussion.class,
            join = OFFICE_JOIN,
            where = ACTIVE_MEMBERSHIP_WHERE)
    void discussionRead();

    @JpqlRowLevelPolicy(entityClass = SourceDocument.class,
            join = OFFICE_JOIN,
            where = ACTIVE_MEMBERSHIP_WHERE)
    void sourceDocumentRead();

    @JpqlRowLevelPolicy(entityClass = ChatMessage.class,
            join = OFFICE_JOIN,
            where = ACTIVE_MEMBERSHIP_WHERE)
    void chatMessageRead();

    @JpqlRowLevelPolicy(entityClass = EditorialMemory.class,
            join = OFFICE_JOIN,
            where = ACTIVE_MEMBERSHIP_WHERE)
    void editorialMemoryRead();

    @JpqlRowLevelPolicy(entityClass = Event.class,
            join = OFFICE_JOIN,
            where = ACTIVE_MEMBERSHIP_WHERE)
    void eventRead();

    @JpqlRowLevelPolicy(entityClass = ModelConnection.class,
            join = OFFICE_JOIN,
            where = ACTIVE_MEMBERSHIP_WHERE)
    void modelConnectionRead();

    @JpqlRowLevelPolicy(entityClass = UsageRecord.class,
            join = OFFICE_JOIN,
            where = ACTIVE_MEMBERSHIP_WHERE)
    void usageRecordRead();

    /**
     * An office has no members before it is stored, so a user restricted by this role cannot
     * create an office. Offices are created with the {@code admin} role.
     */
    @PredicateRowLevelPolicy(entityClass = EditorialOffice.class,
            actions = {RowLevelPolicyAction.CREATE})
    default RowLevelBiPredicate<EditorialOffice, ApplicationContext> editorialOfficeCreate() {
        return (office, applicationContext) -> false;
    }

    @PredicateRowLevelPolicy(entityClass = EditorialOffice.class,
            actions = {RowLevelPolicyAction.UPDATE, RowLevelPolicyAction.DELETE})
    default RowLevelBiPredicate<EditorialOffice, ApplicationContext> editorialOfficeUpdateDelete() {
        return (office, applicationContext) -> applicationContext.getBean(OfficeMembershipGuard.class)
                .hasActiveMembership(office);
    }

    @PredicateRowLevelPolicy(entityClass = Membership.class,
            actions = {RowLevelPolicyAction.CREATE, RowLevelPolicyAction.UPDATE, RowLevelPolicyAction.DELETE})
    default RowLevelBiPredicate<Membership, ApplicationContext> membershipWrite() {
        return (membership, applicationContext) -> applicationContext.getBean(OfficeMembershipGuard.class)
                .hasActiveMembership(membership.getOffice());
    }

    @PredicateRowLevelPolicy(entityClass = OfficeSettings.class,
            actions = {RowLevelPolicyAction.CREATE, RowLevelPolicyAction.UPDATE, RowLevelPolicyAction.DELETE})
    default RowLevelBiPredicate<OfficeSettings, ApplicationContext> officeSettingsWrite() {
        return (settings, applicationContext) -> applicationContext.getBean(OfficeMembershipGuard.class)
                .hasActiveMembership(settings.getOffice());
    }

    @PredicateRowLevelPolicy(entityClass = Dictionary.class,
            actions = {RowLevelPolicyAction.CREATE, RowLevelPolicyAction.UPDATE, RowLevelPolicyAction.DELETE})
    default RowLevelBiPredicate<Dictionary, ApplicationContext> dictionaryWrite() {
        return (dictionary, applicationContext) -> applicationContext.getBean(OfficeMembershipGuard.class)
                .hasActiveMembership(dictionary.getOffice());
    }

    @PredicateRowLevelPolicy(entityClass = DictionaryEntry.class,
            actions = {RowLevelPolicyAction.CREATE, RowLevelPolicyAction.UPDATE, RowLevelPolicyAction.DELETE})
    default RowLevelBiPredicate<DictionaryEntry, ApplicationContext> dictionaryEntryWrite() {
        return (entry, applicationContext) -> applicationContext.getBean(OfficeMembershipGuard.class)
                .hasActiveMembership(entry.getOffice());
    }

    @PredicateRowLevelPolicy(entityClass = ArticleProfile.class,
            actions = {RowLevelPolicyAction.CREATE, RowLevelPolicyAction.UPDATE, RowLevelPolicyAction.DELETE})
    default RowLevelBiPredicate<ArticleProfile, ApplicationContext> articleProfileWrite() {
        return (profile, applicationContext) -> applicationContext.getBean(OfficeMembershipGuard.class)
                .hasActiveMembership(profile.getOffice());
    }

    @PredicateRowLevelPolicy(entityClass = Article.class,
            actions = {RowLevelPolicyAction.CREATE, RowLevelPolicyAction.UPDATE, RowLevelPolicyAction.DELETE})
    default RowLevelBiPredicate<Article, ApplicationContext> articleWrite() {
        return (article, applicationContext) -> applicationContext.getBean(OfficeMembershipGuard.class)
                .hasActiveMembership(article.getOffice());
    }

    @PredicateRowLevelPolicy(entityClass = Digest.class,
            actions = {RowLevelPolicyAction.CREATE, RowLevelPolicyAction.UPDATE, RowLevelPolicyAction.DELETE})
    default RowLevelBiPredicate<Digest, ApplicationContext> digestWrite() {
        return (digest, applicationContext) -> applicationContext.getBean(OfficeMembershipGuard.class)
                .hasActiveMembership(digest.getOffice());
    }

    @PredicateRowLevelPolicy(entityClass = DigestItem.class,
            actions = {RowLevelPolicyAction.CREATE, RowLevelPolicyAction.UPDATE, RowLevelPolicyAction.DELETE})
    default RowLevelBiPredicate<DigestItem, ApplicationContext> digestItemWrite() {
        return (item, applicationContext) -> applicationContext.getBean(OfficeMembershipGuard.class)
                .hasActiveMembership(item.getDigest().getOffice());
    }

    @PredicateRowLevelPolicy(entityClass = TextVersion.class,
            actions = {RowLevelPolicyAction.CREATE, RowLevelPolicyAction.UPDATE, RowLevelPolicyAction.DELETE})
    default RowLevelBiPredicate<TextVersion, ApplicationContext> textVersionWrite() {
        return (version, applicationContext) -> applicationContext.getBean(OfficeMembershipGuard.class)
                .hasActiveMembership(version.getOffice());
    }

    @PredicateRowLevelPolicy(entityClass = CheckRun.class,
            actions = {RowLevelPolicyAction.CREATE, RowLevelPolicyAction.UPDATE, RowLevelPolicyAction.DELETE})
    default RowLevelBiPredicate<CheckRun, ApplicationContext> checkRunWrite() {
        return (run, applicationContext) -> applicationContext.getBean(OfficeMembershipGuard.class)
                .hasActiveMembership(run.getOffice());
    }

    @PredicateRowLevelPolicy(entityClass = Finding.class,
            actions = {RowLevelPolicyAction.CREATE, RowLevelPolicyAction.UPDATE, RowLevelPolicyAction.DELETE})
    default RowLevelBiPredicate<Finding, ApplicationContext> findingWrite() {
        return (finding, applicationContext) -> applicationContext.getBean(OfficeMembershipGuard.class)
                .hasActiveMembership(finding.getOffice());
    }

    @PredicateRowLevelPolicy(entityClass = Anchor.class,
            actions = {RowLevelPolicyAction.CREATE, RowLevelPolicyAction.UPDATE, RowLevelPolicyAction.DELETE})
    default RowLevelBiPredicate<Anchor, ApplicationContext> anchorWrite() {
        return (anchor, applicationContext) -> applicationContext.getBean(OfficeMembershipGuard.class)
                .hasActiveMembership(anchor.getOffice());
    }

    @PredicateRowLevelPolicy(entityClass = Source.class,
            actions = {RowLevelPolicyAction.CREATE, RowLevelPolicyAction.UPDATE, RowLevelPolicyAction.DELETE})
    default RowLevelBiPredicate<Source, ApplicationContext> sourceWrite() {
        return (source, applicationContext) -> applicationContext.getBean(OfficeMembershipGuard.class)
                .hasActiveMembership(source.getOffice());
    }

    @PredicateRowLevelPolicy(entityClass = Discussion.class,
            actions = {RowLevelPolicyAction.CREATE, RowLevelPolicyAction.UPDATE, RowLevelPolicyAction.DELETE})
    default RowLevelBiPredicate<Discussion, ApplicationContext> discussionWrite() {
        return (discussion, applicationContext) -> applicationContext.getBean(OfficeMembershipGuard.class)
                .hasActiveMembership(discussion.getOffice());
    }

    @PredicateRowLevelPolicy(entityClass = SourceDocument.class,
            actions = {RowLevelPolicyAction.CREATE, RowLevelPolicyAction.UPDATE, RowLevelPolicyAction.DELETE})
    default RowLevelBiPredicate<SourceDocument, ApplicationContext> sourceDocumentWrite() {
        return (sourceDocument, applicationContext) -> applicationContext.getBean(OfficeMembershipGuard.class)
                .hasActiveMembership(sourceDocument.getOffice());
    }

    @PredicateRowLevelPolicy(entityClass = ChatMessage.class,
            actions = {RowLevelPolicyAction.CREATE, RowLevelPolicyAction.UPDATE, RowLevelPolicyAction.DELETE})
    default RowLevelBiPredicate<ChatMessage, ApplicationContext> chatMessageWrite() {
        return (chatMessage, applicationContext) -> applicationContext.getBean(OfficeMembershipGuard.class)
                .hasActiveMembership(chatMessage.getOffice());
    }

    @PredicateRowLevelPolicy(entityClass = EditorialMemory.class,
            actions = {RowLevelPolicyAction.CREATE, RowLevelPolicyAction.UPDATE, RowLevelPolicyAction.DELETE})
    default RowLevelBiPredicate<EditorialMemory, ApplicationContext> editorialMemoryWrite() {
        return (memory, applicationContext) -> applicationContext.getBean(OfficeMembershipGuard.class)
                .hasActiveMembership(memory.getOffice());
    }

    @PredicateRowLevelPolicy(entityClass = Media.class,
            actions = {RowLevelPolicyAction.CREATE, RowLevelPolicyAction.UPDATE, RowLevelPolicyAction.DELETE})
    default RowLevelBiPredicate<Media, ApplicationContext> mediaWrite() {
        return (media, applicationContext) -> applicationContext.getBean(OfficeMembershipGuard.class)
                .hasActiveMembership(media.getOffice());
    }

    @PredicateRowLevelPolicy(entityClass = Import.class,
            actions = {RowLevelPolicyAction.CREATE, RowLevelPolicyAction.UPDATE, RowLevelPolicyAction.DELETE})
    default RowLevelBiPredicate<Import, ApplicationContext> importWrite() {
        return (importEntity, applicationContext) -> applicationContext.getBean(OfficeMembershipGuard.class)
                .hasActiveMembership(importEntity.getOffice());
    }

    @PredicateRowLevelPolicy(entityClass = Export.class,
            actions = {RowLevelPolicyAction.CREATE, RowLevelPolicyAction.UPDATE, RowLevelPolicyAction.DELETE})
    default RowLevelBiPredicate<Export, ApplicationContext> exportWrite() {
        return (export, applicationContext) -> applicationContext.getBean(OfficeMembershipGuard.class)
                .hasActiveMembership(export.getOffice());
    }

    @PredicateRowLevelPolicy(entityClass = Event.class,
            actions = {RowLevelPolicyAction.CREATE})
    default RowLevelBiPredicate<Event, ApplicationContext> eventCreate() {
        return (event, applicationContext) -> applicationContext.getBean(OfficeMembershipGuard.class)
                .hasActiveMembership(event.getOffice());
    }

    @PredicateRowLevelPolicy(entityClass = ReleaseDecision.class,
            actions = {RowLevelPolicyAction.CREATE})
    default RowLevelBiPredicate<ReleaseDecision, ApplicationContext> releaseDecisionCreate() {
        return (decision, applicationContext) -> applicationContext.getBean(OfficeMembershipGuard.class)
                .hasActiveMembership(decision.getOffice());
    }

    @PredicateRowLevelPolicy(entityClass = GlossaryDecision.class,
            actions = {RowLevelPolicyAction.CREATE})
    default RowLevelBiPredicate<GlossaryDecision, ApplicationContext> glossaryDecisionCreate() {
        return (decision, applicationContext) -> applicationContext.getBean(OfficeMembershipGuard.class)
                .hasActiveMembership(decision.getOffice());
    }

    @PredicateRowLevelPolicy(entityClass = ArticlePublication.class,
            actions = {RowLevelPolicyAction.CREATE, RowLevelPolicyAction.UPDATE})
    default RowLevelBiPredicate<ArticlePublication, ApplicationContext> articlePublicationWrite() {
        return (publication, applicationContext) -> applicationContext.getBean(OfficeMembershipGuard.class)
                .hasActiveMembership(publication.getOffice());
    }

    @PredicateRowLevelPolicy(entityClass = PublicationTarget.class,
            actions = {RowLevelPolicyAction.CREATE, RowLevelPolicyAction.UPDATE, RowLevelPolicyAction.DELETE})
    default RowLevelBiPredicate<PublicationTarget, ApplicationContext> publicationTargetWrite() {
        return (target, applicationContext) -> applicationContext.getBean(OfficeMembershipGuard.class)
                .hasActiveMembership(target.getOffice());
    }

    @PredicateRowLevelPolicy(entityClass = Event.class,
            actions = {RowLevelPolicyAction.UPDATE, RowLevelPolicyAction.DELETE})
    default RowLevelBiPredicate<Event, ApplicationContext> eventUpdateDelete() {
        return (event, applicationContext) -> false;
    }

    @PredicateRowLevelPolicy(entityClass = ModelConnection.class,
            actions = {RowLevelPolicyAction.CREATE, RowLevelPolicyAction.UPDATE, RowLevelPolicyAction.DELETE})
    default RowLevelBiPredicate<ModelConnection, ApplicationContext> modelConnectionWrite() {
        return (connection, applicationContext) -> connection.getOffice() != null
                && applicationContext.getBean(OfficeMembershipGuard.class)
                .hasActiveMembership(connection.getOffice());
    }

    @PredicateRowLevelPolicy(entityClass = UsageRecord.class,
            actions = {RowLevelPolicyAction.CREATE, RowLevelPolicyAction.UPDATE, RowLevelPolicyAction.DELETE})
    default RowLevelBiPredicate<UsageRecord, ApplicationContext> usageRecordWrite() {
        return (record, applicationContext) -> applicationContext.getBean(OfficeMembershipGuard.class)
                .hasActiveMembership(record.getOffice());
    }

    /**
     * Lets a restricted user change only their own record, which is what {@code PATCH /me} needs.
     * The {@code member} resource role grants UPDATE on {@code User}; this policy narrows it.
     */
    @PredicateRowLevelPolicy(entityClass = User.class,
            actions = {RowLevelPolicyAction.UPDATE, RowLevelPolicyAction.DELETE})
    default RowLevelBiPredicate<User, ApplicationContext> userSelfWrite() {
        return (user, applicationContext) -> applicationContext.getBean(OfficeMembershipGuard.class)
                .isCurrentUser(user);
    }
}
