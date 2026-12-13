// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.UserMembershipInvite;
import com.digitilius.editoriallab.security.EditorRole;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.OwnArticlesRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.security.UiMinimalRole;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.security.SystemAuthenticator;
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

/**
 * Checks that the «create user and membership» dialog service gives the new user the Jmix roles
 * needed to sign in and use the API.
 */
@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class UserInviteServiceTest {

    @Autowired
    DataManager dataManager;

    @Autowired
    UserInviteService userInviteService;

    @Autowired
    SystemAuthenticator systemAuthenticator;

    final List<Object> toRemove = new ArrayList<>();
    EditorialOffice office;

    @Test
    void authorGetsMemberIsolationAndUiMinimalRoles() {
        Membership membership = invite("invite-author", MembershipRole.AUTHOR);

        assertThat(roleAssignments(membership.getUser().getUsername()))
                .containsExactlyInAnyOrder(
                        MemberRole.CODE + ":" + RoleAssignmentRoleType.RESOURCE,
                        UiMinimalRole.CODE + ":" + RoleAssignmentRoleType.RESOURCE,
                        IsolationRole.CODE + ":" + RoleAssignmentRoleType.ROW_LEVEL,
                        OwnArticlesRole.CODE + ":" + RoleAssignmentRoleType.ROW_LEVEL);
    }

    @Test
    void editorAlsoGetsEditorRole() {
        Membership membership = invite("invite-editor", MembershipRole.EDITOR);

        assertThat(roleAssignments(membership.getUser().getUsername()))
                .containsExactlyInAnyOrder(
                        MemberRole.CODE + ":" + RoleAssignmentRoleType.RESOURCE,
                        EditorRole.CODE + ":" + RoleAssignmentRoleType.RESOURCE,
                        UiMinimalRole.CODE + ":" + RoleAssignmentRoleType.RESOURCE,
                        IsolationRole.CODE + ":" + RoleAssignmentRoleType.ROW_LEVEL,
                        OwnArticlesRole.CODE + ":" + RoleAssignmentRoleType.ROW_LEVEL);
    }

    @Test
    void createdUserSeesOnlyOwnOffice() {
        Membership membership = invite("invite-visible", MembershipRole.AUTHOR);
        EditorialOffice other = createOffice("other");

        List<EditorialOffice> visible = systemAuthenticator.withUser(membership.getUser().getUsername(),
                () -> dataManager.load(EditorialOffice.class).all().list());

        assertThat(visible).extracting(EditorialOffice::getId)
                .contains(office.getId())
                .doesNotContain(other.getId());
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.prepareOfficeTeardownFromObjects(dataManager, toRemove);
        for (int i = toRemove.size() - 1; i >= 0; i--) {
            try {
                dataManager.save(new SaveContext().removing(toRemove.get(i)));
            } catch (RuntimeException ignored) {
                // The entity may be already removed.
            }
        }
    }

    private Membership invite(String prefix, MembershipRole role) {
        office = createOffice(prefix);
        UserMembershipInvite invite = dataManager.create(UserMembershipInvite.class);
        invite.setUsername(prefix + "-" + System.nanoTime());
        invite.setPassword("secret");
        invite.setOffice(office);
        invite.setRole(role);
        invite.setActive(true);
        Membership membership = userInviteService.createUserWithMembership(invite);

        toRemove.addAll(dataManager.load(RoleAssignmentEntity.class)
                .query("select r from sec_RoleAssignmentEntity r where r.username = :username")
                .parameter("username", invite.getUsername())
                .list());
        toRemove.add(membership);
        toRemove.add(dataManager.load(User.class).id(membership.getUser().getId()).one());
        return membership;
    }

    private EditorialOffice createOffice(String suffix) {
        EditorialOffice created = dataManager.create(EditorialOffice.class);
        created.setName("Invite office " + suffix);
        created.setSlug("invite-" + suffix + "-" + System.nanoTime());
        created = dataManager.save(created);
        toRemove.add(0, created);
        return created;
    }

    private List<String> roleAssignments(String username) {
        return dataManager.load(RoleAssignmentEntity.class)
                .query("select r from sec_RoleAssignmentEntity r where r.username = :username")
                .parameter("username", username)
                .list()
                .stream()
                .map(r -> r.getRoleCode() + ":" + r.getRoleType())
                .toList();
    }
}
