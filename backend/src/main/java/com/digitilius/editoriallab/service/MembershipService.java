// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import io.jmix.core.DataManager;
import io.jmix.core.EntityStates;
import io.jmix.core.validation.CustomValidationException;
import org.springframework.lang.Nullable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Membership logic: the role of a user in an office, membership checks and the last-editor rule.
 * Rights in a specific office are checked against the active membership in that office
 * (see {@code docs/architecture/security-roles.md}).
 */
@Service("editlab_MembershipService")
public class MembershipService {

    private final DataManager dataManager;
    private final EntityStates entityStates;

    public MembershipService(DataManager dataManager, EntityStates entityStates) {
        this.dataManager = dataManager;
        this.entityStates = entityStates;
    }

    /**
     * Returns the role of the user in the office if the user has an active membership there.
     */
    @Transactional(readOnly = true)
    public Optional<MembershipRole> findRole(UUID userId, UUID officeId) {
        return dataManager.load(Membership.class)
                .query("select m from editlab_Membership m " +
                        "where m.user.id = :userId and m.office.id = :officeId and m.active = true")
                .parameter("userId", userId)
                .parameter("officeId", officeId)
                .optional()
                .map(Membership::getRole);
    }

    /**
     * Returns {@code true} if the user is an active member of the office, whatever the role is.
     */
    @Transactional(readOnly = true)
    public boolean isActiveMember(UUID userId, UUID officeId) {
        return findRole(userId, officeId).isPresent();
    }

    /**
     * Checks that the user is an active member of the office and has one of the allowed roles.
     * <p>
     * The concrete action-to-role mapping ({@code finding.decide}, {@code article.release},
     * {@code memory.write}, {@code office.settings}, ...) is not specified yet, so callers pass the
     * roles they need. See {@code docs/questions.md}.
     *
     * @return the role of the user in the office
     * @throws AccessDeniedException if the user is not an active member or the role is not allowed
     */
    // TODO(question-1): replace the explicit allowed roles with a designed action-to-role mapping.
    @Transactional(readOnly = true)
    public MembershipRole requireRole(UUID userId, UUID officeId, MembershipRole... allowedRoles) {
        MembershipRole role = findRole(userId, officeId)
                .orElseThrow(() -> new AccessDeniedException("User is not an active member of the office"));
        for (MembershipRole allowedRole : allowedRoles) {
            if (allowedRole == role) {
                return role;
            }
        }
        throw new AccessDeniedException(
                "User role '%s' is not allowed for this action".formatted(role.getId()));
    }

    /**
     * Validates a save of a membership before it reaches the data store.
     * New memberships are never blocked.
     * <p>
     * This is the eager check of the Membership Update Service. The authoritative check for every save
     * and remove, including plain {@code DataManager} calls, is done by the update service listener.
     */
    public void validateSave(Membership membership) {
        if (membership.getId() == null || entityStates.isNew(membership)) {
            return;
        }
        Membership previous = dataManager.load(Membership.class).id(membership.getId()).optional().orElse(null);
        if (previous == null || previous == membership) {
            // The previous state is unknown or already overwritten in the persistence context.
            // The entity change listener enforces the rule for every save anyway.
            return;
        }
        validateChange(membership, membership.getId(),
                previous.getRole(), isActive(previous), officeId(previous));
    }

    /**
     * Validates removal of a membership against the last-editor rule.
     */
    public void validateRemoval(Membership membership) {
        if (membership == null) {
            return;
        }
        validateRemoval(membership.getId(), officeId(membership), membership.getRole(), isActive(membership));
    }

    /**
     * Validates removal of a membership from an office when only its previous values are known.
     * Used by the Membership Update Service listener.
     */
    public void validateRemoval(UUID membershipId, @Nullable UUID officeId,
                                @Nullable MembershipRole role, boolean active) {
        if (officeId == null || !isActiveEditor(role, active)) {
            return;
        }
        requireAnotherActiveEditor(officeId, membershipId);
    }

    /**
     * Validates a change of an existing membership against the last-editor rule: the change is rejected
     * if the previous office would be left without any active editor.
     *
     * @param updated          membership in its new state
     * @param membershipId     identifier of the membership
     * @param previousRole     role before the change
     * @param previousActive   active flag before the change
     * @param previousOfficeId office before the change
     */
    public void validateChange(Membership updated, UUID membershipId,
                               @Nullable MembershipRole previousRole, boolean previousActive,
                               @Nullable UUID previousOfficeId) {
        if (previousOfficeId == null || !isActiveEditor(previousRole, previousActive)) {
            return;
        }
        if (isActiveEditor(updated.getRole(), isActive(updated))
                && Objects.equals(previousOfficeId, officeId(updated))) {
            // The membership is still an active editor of the same office, nothing is lost.
            return;
        }
        requireAnotherActiveEditor(previousOfficeId, membershipId);
    }

    /**
     * Rejects the change when no other active editor remains in the office.
     * <p>
     * Concurrent changes are not locked: two transactions can concurrently see each other's editor as
     * remaining and remove both. A stricter check would need a row lock or a serializable transaction.
     */
    private void requireAnotherActiveEditor(UUID officeId, UUID excludedMembershipId) {
        Long otherEditors = dataManager.loadValue(
                        "select count(m) from editlab_Membership m " +
                                "where m.office.id = :officeId and m.role = :role " +
                                "and m.active = true and m.id <> :excludedId",
                        Long.class)
                .parameter("officeId", officeId)
                .parameter("role", MembershipRole.EDITOR.getId())
                .parameter("excludedId", excludedMembershipId)
                .one();
        if (otherEditors == null || otherEditors == 0) {
            throw new CustomValidationException(
                    "Cannot remove, deactivate or demote the last active editor of the office '%s'"
                            .formatted(officeId));
        }
    }

    private static boolean isActiveEditor(@Nullable MembershipRole role, boolean active) {
        return active && role == MembershipRole.EDITOR;
    }

    private static boolean isActive(Membership membership) {
        return Boolean.TRUE.equals(membership.getActive());
    }

    @Nullable
    private static UUID officeId(Membership membership) {
        return membership.getOffice() == null ? null : membership.getOffice().getId();
    }
}
