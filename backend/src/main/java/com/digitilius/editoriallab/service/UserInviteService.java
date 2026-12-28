// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.UserMembershipInvite;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service("editlab_UserInviteService")
public class UserInviteService {

    private final DataManager dataManager;
    private final PasswordEncoder passwordEncoder;
    private final JmixMembershipRoleAssignments membershipRoleAssignments;

    public UserInviteService(DataManager dataManager,
                             PasswordEncoder passwordEncoder,
                             JmixMembershipRoleAssignments membershipRoleAssignments) {
        this.dataManager = dataManager;
        this.passwordEncoder = passwordEncoder;
        this.membershipRoleAssignments = membershipRoleAssignments;
    }

    /**
     * Creates the user, their membership and the Jmix role assignments in one transaction.
     * <p>
     * Every created user gets the {@code member} and {@code ui-minimal} resource roles and the
     * {@code isolation} row-level role, so that they can see only the data of their offices. A user
     * invited as an editor also gets the {@code editor} resource role. The set of roles mirrors the
     * first-slice seed users.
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
        membershipRoleAssignments.addTo(saveContext, user.getUsername(), invite.getRole());
        return dataManager.save(saveContext).get(membership);
    }
}