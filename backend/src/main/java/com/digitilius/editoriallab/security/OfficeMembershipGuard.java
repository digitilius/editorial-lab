// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.security;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.service.MembershipService;
import io.jmix.core.security.CurrentAuthentication;
import org.springframework.lang.Nullable;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;

/**
 * Checks the office membership of the current user for row-level write predicates.
 * <p>
 * Row-level JPQL policies restrict loaded roots only. Write operations (create, update, delete)
 * are checked by predicates, and those predicates need the current user's identity, so the check
 * is delegated to this bean.
 */
@Component("editlab_OfficeMembershipGuard")
public class OfficeMembershipGuard {

    private final CurrentAuthentication currentAuthentication;
    private final MembershipService membershipService;

    public OfficeMembershipGuard(CurrentAuthentication currentAuthentication,
                                 MembershipService membershipService) {
        this.currentAuthentication = currentAuthentication;
        this.membershipService = membershipService;
    }

    /**
     * Returns {@code true} if the current user has an active membership in the given office.
     * An office without an identifier is not yet stored, so no membership can exist for it.
     */
    public boolean hasActiveMembership(@Nullable EditorialOffice office) {
        if (office == null || office.getId() == null) {
            return false;
        }
        UserDetails userDetails = currentAuthentication.getUser();
        if (!(userDetails instanceof User user) || user.getId() == null) {
            return false;
        }
        return membershipService.isActiveMember(user.getId(), office.getId());
    }

    /**
     * Returns {@code true} if the given user record is the current user's own record.
     */
    public boolean isCurrentUser(@Nullable User user) {
        if (user == null || user.getId() == null) {
            return false;
        }
        UserDetails userDetails = currentAuthentication.getUser();
        return userDetails instanceof User current && user.getId().equals(current.getId());
    }
}
