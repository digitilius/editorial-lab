// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.security;

import com.digitilius.editoriallab.entity.ArticleProfile;
import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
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
