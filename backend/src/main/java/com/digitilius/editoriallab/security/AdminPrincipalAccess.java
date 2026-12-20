// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.security;

import io.jmix.core.UnconstrainedDataManager;
import io.jmix.core.security.CurrentAuthentication;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;

/**
 * Whether the current security principal may perform admin-only office settings changes.
 */
@Component("editlab_AdminPrincipalAccess")
public class AdminPrincipalAccess {

    private static final String SYSTEM_USERNAME = "system";

    private final CurrentAuthentication currentAuthentication;
    private final UnconstrainedDataManager dataManager;

    public AdminPrincipalAccess(CurrentAuthentication currentAuthentication, UnconstrainedDataManager dataManager) {
        this.currentAuthentication = currentAuthentication;
        this.dataManager = dataManager;
    }

    /**
     * {@code true} for the Jmix system user, seed paths, or a user with the UI {@link AdminRole}.
     */
    public boolean isAdminOrSystem() {
        UserDetails user = currentAuthentication.getUser();
        if (user == null) {
            return true;
        }
        String username = user.getUsername();
        if (username == null || SYSTEM_USERNAME.equalsIgnoreCase(username)) {
            return true;
        }
        Long count = dataManager.loadValue(
                        "select count(r) from sec_RoleAssignmentEntity r "
                                + "where r.username = :username "
                                + "and r.roleCode = :roleCode "
                                + "and r.roleType = :roleType",
                        Long.class)
                .parameter("username", username)
                .parameter("roleCode", AdminRole.CODE)
                .parameter("roleType", RoleAssignmentRoleType.RESOURCE)
                .one();
        return count != null && count > 0;
    }
}