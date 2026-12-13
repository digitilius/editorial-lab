// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.security;

import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.core.AccessManager;
import io.jmix.core.security.SystemAuthenticator;
import io.jmix.flowui.accesscontext.UiShowViewContext;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class AdminScreensAccessTest {

    private static final List<String> ADMIN_VIEW_IDS = List.of(
            "editlab_EditorialOffice.list",
            "editlab_EditorialOffice.detail",
            "editlab_Membership.list",
            "editlab_Membership.detail",
            "editlab_UserMembershipInvite.detail"
    );

    @Autowired
    DataManager dataManager;

    @Autowired
    AccessManager accessManager;

    @Autowired
    SystemAuthenticator systemAuthenticator;

    final List<RoleAssignmentEntity> roleAssignments = new ArrayList<>();
    final List<User> users = new ArrayList<>();

    @Test
    void adminRoleCanOpenAdminScreens() {
        for (String viewId : ADMIN_VIEW_IDS) {
            UiShowViewContext context = new UiShowViewContext(viewId);
            systemAuthenticator.withUser("admin", () -> {
                accessManager.applyRegisteredConstraints(context);
                return null;
            });
            assertThat(context.isPermitted())
                    .as("admin should access view %s", viewId)
                    .isTrue();
        }
    }

    @Test
    void memberWithoutAdminRoleCannotOpenAdminScreens() {
        User member = createUser("ui-member");
        assignRole(member, MemberRole.CODE, RoleAssignmentRoleType.RESOURCE);

        for (String viewId : ADMIN_VIEW_IDS) {
            UiShowViewContext context = new UiShowViewContext(viewId);
            systemAuthenticator.withUser(member.getUsername(), () -> {
                accessManager.applyRegisteredConstraints(context);
                return null;
            });
            assertThat(context.isPermitted())
                    .as("member should not access view %s", viewId)
                    .isFalse();
        }
    }

    @AfterEach
    void tearDown() {
        roleAssignments.forEach(dataManager::remove);
        users.forEach(dataManager::remove);
    }

    private User createUser(String suffix) {
        User user = dataManager.create(User.class);
        user.setUsername("admin-screen-" + suffix + "-" + System.nanoTime());
        user = dataManager.save(user);
        users.add(user);
        return user;
    }

    private void assignRole(User user, String roleCode, String roleType) {
        RoleAssignmentEntity assignment = dataManager.create(RoleAssignmentEntity.class);
        assignment.setUsername(user.getUsername());
        assignment.setRoleCode(roleCode);
        assignment.setRoleType(roleType);
        roleAssignments.add(dataManager.save(assignment));
    }
}