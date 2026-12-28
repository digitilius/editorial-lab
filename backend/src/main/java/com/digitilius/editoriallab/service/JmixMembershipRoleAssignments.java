// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.security.EditorRole;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.security.OwnArticlesRole;
import com.digitilius.editoriallab.security.UiMinimalRole;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component("editlab_JmixMembershipRoleAssignments")
public class JmixMembershipRoleAssignments {

    private final DataManager dataManager;

    public JmixMembershipRoleAssignments(DataManager dataManager) {
        this.dataManager = dataManager;
    }

    public List<RoleAssignmentEntity> assignmentsFor(String username, MembershipRole membershipRole) {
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

    public void addTo(SaveContext saveContext, String username, MembershipRole membershipRole) {
        assignmentsFor(username, membershipRole).forEach(saveContext::saving);
    }

    private RoleAssignmentEntity roleAssignment(String username, String roleCode, String roleType) {
        RoleAssignmentEntity assignment = dataManager.create(RoleAssignmentEntity.class);
        assignment.setUsername(username);
        assignment.setRoleCode(roleCode);
        assignment.setRoleType(roleType);
        return assignment;
    }
}