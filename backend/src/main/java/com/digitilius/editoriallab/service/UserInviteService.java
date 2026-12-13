// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.UserMembershipInvite;
import com.digitilius.editoriallab.security.EditorRole;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.OwnArticlesRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.security.UiMinimalRole;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

@Service("editlab_UserInviteService")
public class UserInviteService {

    private final DataManager dataManager;
    private final PasswordEncoder passwordEncoder;

    public UserInviteService(DataManager dataManager, PasswordEncoder passwordEncoder) {
        this.dataManager = dataManager;
        this.passwordEncoder = passwordEncoder;
    }

    /**
     * Creates the user, their membership and the Jmix role assignments in one transaction.
     * <p>
     * Every created user gets the {@code member} and {@code ui-minimal} resource roles and the
     * {@code isolation} row-level role, so that they can sign in and see only the data of their
     * offices. A user invited as an editor also gets the {@code editor} resource role. The set of
     * roles mirrors the one of the first-slice seed users.
     */
    @Transactional
    public Membership createUserWithMembership(UserMembershipInvite invite) {
        User user = dataManager.create(User.class);
        user.setUsername(invite.getUsername());
        user.setPassword(passwordEncoder.encode(invite.getPassword()));
        user.setFirstName(invite.getFirstName());
        user.setLastName(invite.getLastName());
        user.setEmail(invite.getEmail());

        Membership membership = dataManager.create(Membership.class);
        membership.setUser(user);
        membership.setOffice(invite.getOffice());
        membership.setRole(invite.getRole());
        membership.setActive(Boolean.TRUE.equals(invite.getActive()));

        SaveContext saveContext = new SaveContext().saving(user).saving(membership);
        roleAssignments(user.getUsername(), invite.getRole()).forEach(saveContext::saving);
        return dataManager.save(saveContext).get(membership);
    }

    private List<RoleAssignmentEntity> roleAssignments(String username, MembershipRole membershipRole) {
        List<RoleAssignmentEntity> assignments = new ArrayList<>();
        assignments.add(roleAssignment(username, MemberRole.CODE, RoleAssignmentRoleType.RESOURCE));
        if (membershipRole == MembershipRole.EDITOR) {
            assignments.add(roleAssignment(username, EditorRole.CODE, RoleAssignmentRoleType.RESOURCE));
        }
        assignments.add(roleAssignment(username, IsolationRole.CODE, RoleAssignmentRoleType.ROW_LEVEL));
        assignments.add(roleAssignment(username, OwnArticlesRole.CODE, RoleAssignmentRoleType.ROW_LEVEL));
        assignments.add(roleAssignment(username, UiMinimalRole.CODE, RoleAssignmentRoleType.RESOURCE));
        return assignments;
    }

    private RoleAssignmentEntity roleAssignment(String username, String roleCode, String roleType) {
        RoleAssignmentEntity assignment = dataManager.create(RoleAssignmentEntity.class);
        assignment.setUsername(username);
        assignment.setRoleCode(roleCode);
        assignment.setRoleType(roleType);
        return assignment;
    }
}
