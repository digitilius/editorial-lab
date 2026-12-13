// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.security.NotOfficeMemberException;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import io.jmix.core.DataManager;
import io.jmix.core.Id;
import io.jmix.core.event.AttributeChanges;
import io.jmix.core.event.EntityChangedEvent;
import io.jmix.core.validation.CustomValidationException;
import org.springframework.context.event.EventListener;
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
 * <p>
 * The entity change listener at the bottom is the single guard of the last-editor rule for every save
 * and remove path, including plain {@code DataManager} calls.
 */
@Service("editlab_MembershipService")
public class MembershipService {

    private final DataManager dataManager;

    public MembershipService(DataManager dataManager) {
        this.dataManager = dataManager;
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
     * Returns the active membership id of the user in the office, if any.
     */
    @Transactional(readOnly = true)
    public Optional<UUID> findMembershipId(UUID userId, UUID officeId) {
        return findActiveMembership(userId, officeId).map(Membership::getId);
    }

    /**
     * Returns the active membership of the user in the office, if any.
     */
    @Transactional(readOnly = true)
    public Optional<Membership> findActiveMembership(UUID userId, UUID officeId) {
        return dataManager.load(Membership.class)
                .query("select m from editlab_Membership m "
                        + "where m.user.id = :userId and m.office.id = :officeId and m.active = true")
                .parameter("userId", userId)
                .parameter("officeId", officeId)
                .optional();
    }

    /**
     * Checks that the user is an active member of the office and has one of the allowed roles.
     * <p>
     * The concrete action-to-role mapping ({@code finding.decide}, {@code article.release},
     * {@code memory.write}, {@code office.settings}, ...) is not specified yet, so callers pass the
     * roles they need. See {@code docs/questions.md}.
     *
     * @return the role of the user in the office
     * @throws NotOfficeMemberException if the user is not an active member of the office
     * @throws AccessDeniedException if the role is not allowed for this action
     */
    // TODO(question-1): replace the explicit allowed roles with a designed action-to-role mapping.
    @Transactional(readOnly = true)
    public MembershipRole requireRole(UUID userId, UUID officeId, MembershipRole... allowedRoles) {
        MembershipRole role = findRole(userId, officeId)
                .orElseThrow(NotOfficeMemberException::new);
        for (MembershipRole allowedRole : allowedRoles) {
            if (allowedRole == role) {
                return role;
            }
        }
        throw new AccessDeniedException(
                "User role '%s' is not allowed for this action".formatted(role.getId()));
    }

    /**
     * Enforces the last-editor rule for every membership change, including plain {@code DataManager}
     * calls. This listener is the single guard of the rule for every save and remove path.
     * <p>
     * The event is published before the transaction commit, so an exception rolls the change back.
     */
    @EventListener
    public void onMembershipChanged(EntityChangedEvent<Membership> event) {
        if (event.getType() == EntityChangedEvent.Type.CREATED) {
            // Creating a membership never removes an editor.
            return;
        }

        UUID membershipId = (UUID) event.getEntityId().getValue();
        AttributeChanges changes = event.getChanges();

        // For an update, the event carries only the changed attributes, so the unchanged ones are taken
        // from the current state. For a deletion, the event carries all attributes.
        Membership current = event.getType() == EntityChangedEvent.Type.UPDATED
                ? dataManager.load(Membership.class).id(membershipId).optional().orElse(null)
                : null;

        MembershipRole previousRole = changes.isChanged("role")
                ? role(changes.getOldValue("role"))
                : (current == null ? null : current.getRole());
        boolean previousActive = changes.isChanged("active")
                ? Boolean.TRUE.equals(changes.getOldValue("active"))
                : (current != null && Boolean.TRUE.equals(current.getActive()));
        UUID previousOfficeId = changes.isChanged("office")
                ? officeId(changes.getOldReferenceId("office"))
                : (current == null ? null : officeId(current));

        if (current == null) {
            validateRemoval(membershipId, previousOfficeId, previousRole, previousActive);
        } else {
            validateChange(current, membershipId, previousRole, previousActive, previousOfficeId);
        }
    }

    /**
     * Validates removal of a membership from an office when only its previous values are known.
     * Called by the entity change listener.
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
     * if the previous office would be left without any active editor. Called by the entity change listener.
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
        if (isActiveEditor(updated.getRole(), Boolean.TRUE.equals(updated.getActive()))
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

    @Nullable
    private static UUID officeId(@Nullable Id<EditorialOffice> officeId) {
        return officeId == null ? null : (UUID) officeId.getValue();
    }

    @Nullable
    private static UUID officeId(Membership membership) {
        return membership.getOffice() == null ? null : membership.getOffice().getId();
    }

    @Nullable
    private static MembershipRole role(@Nullable Object value) {
        if (value instanceof MembershipRole membershipRole) {
            return membershipRole;
        }
        if (value instanceof String id) {
            return MembershipRole.fromId(id);
        }
        return null;
    }
}
