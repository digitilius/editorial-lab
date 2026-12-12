// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import io.jmix.core.DataManager;
import io.jmix.core.Id;
import io.jmix.core.RemoveDelegate;
import io.jmix.core.SaveContext;
import io.jmix.core.SaveDelegate;
import io.jmix.core.event.AttributeChanges;
import io.jmix.core.event.EntityChangedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Membership Update Service (Jmix {@link SaveDelegate} / {@link RemoveDelegate}).
 * <p>
 * Generic framework mechanisms (data repositories, generic REST, admin screens) save and remove
 * memberships through this service. The listener at the bottom additionally validates plain
 * {@code DataManager} calls, which bypass the delegates, so the last-editor rule holds for every
 * write path.
 *
 * @see MembershipService#validateRemoval(UUID, UUID, MembershipRole, boolean)
 */
@Component("editlab_MembershipUpdateService")
public class MembershipUpdateService implements SaveDelegate<Membership>, RemoveDelegate<Membership> {

    private final DataManager dataManager;
    private final MembershipService membershipService;

    public MembershipUpdateService(DataManager dataManager, MembershipService membershipService) {
        this.dataManager = dataManager;
        this.membershipService = membershipService;
    }

    @Override
    @Transactional
    public Membership save(Membership entity, SaveContext saveContext) {
        membershipService.validateSave(entity);
        return SaveDelegate.save(dataManager, entity, saveContext);
    }

    @Override
    @Transactional
    public void remove(Membership entity) {
        membershipService.validateRemoval(entity);
        dataManager.remove(entity);
    }

    /**
     * Enforces the last-editor rule for every membership change, including plain {@code DataManager}
     * calls that bypass the delegates above.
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
            membershipService.validateRemoval(membershipId, previousOfficeId, previousRole, previousActive);
        } else {
            membershipService.validateChange(current, membershipId, previousRole, previousActive, previousOfficeId);
        }
    }

    @Nullable
    private static UUID officeId(@Nullable Id<EditorialOffice> officeId) {
        return officeId == null ? null : (UUID) officeId.getValue();
    }

    @Nullable
    private static UUID officeId(@Nullable Membership membership) {
        return membership == null || membership.getOffice() == null
                ? null
                : membership.getOffice().getId();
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
