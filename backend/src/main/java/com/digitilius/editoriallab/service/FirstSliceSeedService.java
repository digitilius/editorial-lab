// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.config.FirstSliceSeedProperties;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EditorialOfficeStatus;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.security.AdminRole;
import com.digitilius.editoriallab.security.EditorRole;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.OwnArticlesRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.security.UiMinimalRole;
import io.jmix.core.DataManager;
import io.jmix.core.security.Authenticated;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Optional;
/**
 * Idempotent first-slice seed: editorial office, settings, admin Jmix role, and demo users Anna
 * (author) and Masha (editor) with memberships and role assignments.
 */
@Service("editlab_FirstSliceSeedService")
public class FirstSliceSeedService {

    private static final Logger LOG = LoggerFactory.getLogger(FirstSliceSeedService.class);

    public static final String ADMIN_USERNAME = "admin";
    public static final String ANNA_USERNAME = "anna";
    public static final String MASHA_USERNAME = "masha";

    private final DataManager dataManager;
    private final PasswordEncoder passwordEncoder;
    private final FirstSliceSeedProperties properties;
    private final AgentIdentityService agentIdentityService;

    public FirstSliceSeedService(DataManager dataManager,
                                 PasswordEncoder passwordEncoder,
                                 FirstSliceSeedProperties properties,
                                 AgentIdentityService agentIdentityService) {
        this.dataManager = dataManager;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
        this.agentIdentityService = agentIdentityService;
    }

    /**
     * Runs the seed under the system user. Safe to call multiple times: existing rows are looked up
     * by slug or username and are not overwritten.
     */
    @Authenticated
    @Transactional
    public void runSeed() {
        EditorialOffice office = findOrCreateOffice();
        ensureOfficeSettings(office);
        ensureRoleAssignment(ADMIN_USERNAME, AdminRole.CODE, RoleAssignmentRoleType.RESOURCE);
        seedDemoUser(
                ANNA_USERNAME,
                "Anna",
                properties.getAnnaPassword(),
                office,
                MembershipRole.AUTHOR,
                List.of(
                        role(MemberRole.CODE, RoleAssignmentRoleType.RESOURCE),
                        role(IsolationRole.CODE, RoleAssignmentRoleType.ROW_LEVEL),
                        role(OwnArticlesRole.CODE, RoleAssignmentRoleType.ROW_LEVEL),
                        role(UiMinimalRole.CODE, RoleAssignmentRoleType.RESOURCE)
                )
        );
        seedDemoUser(
                MASHA_USERNAME,
                "Masha",
                properties.getMashaPassword(),
                office,
                MembershipRole.EDITOR,
                List.of(
                        role(MemberRole.CODE, RoleAssignmentRoleType.RESOURCE),
                        role(EditorRole.CODE, RoleAssignmentRoleType.RESOURCE),
                        role(IsolationRole.CODE, RoleAssignmentRoleType.ROW_LEVEL),
                        role(OwnArticlesRole.CODE, RoleAssignmentRoleType.ROW_LEVEL),
                        role(UiMinimalRole.CODE, RoleAssignmentRoleType.RESOURCE)
                )
        );
        // Agent creation writes users in REQUIRES_NEW transactions; run it only after this
        // transaction commits, otherwise it waits on locks held by the seed transaction itself.
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    backfillOfficeAgents();
                }
            });
        } else {
            backfillOfficeAgents();
        }
    }

    private void backfillOfficeAgents() {
        List<EditorialOffice> offices = dataManager.load(EditorialOffice.class).all().list();
        for (EditorialOffice office : offices) {
            try {
                agentIdentityService.ensureAgent(office.getId());
            } catch (RuntimeException e) {
                LOG.warn(
                        "First-slice seed: could not ensure agent for office {} ({}): {}",
                        office.getId(),
                        office.getSlug(),
                        e.toString());
            }
        }
    }

    private EditorialOffice findOrCreateOffice() {
        Optional<EditorialOffice> existing = dataManager.load(EditorialOffice.class)
                .query("select o from editlab_EditorialOffice o where o.slug = :slug")
                .parameter("slug", properties.getOfficeSlug())
                .optional();
        if (existing.isPresent()) {
            return existing.get();
        }
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName(properties.getOfficeName());
        office.setSlug(properties.getOfficeSlug());
        office.setStatus(EditorialOfficeStatus.ACTIVE);
        return dataManager.save(office);
    }

    private void ensureOfficeSettings(EditorialOffice office) {
        boolean exists = dataManager.loadValue(
                        "select count(s) from editlab_OfficeSettings s where s.office.id = :officeId",
                        Long.class)
                .parameter("officeId", office.getId())
                .one() > 0;
        if (exists) {
            return;
        }
        OfficeSettings settings = dataManager.create(OfficeSettings.class);
        settings.setOffice(office);
        settings.setLlmTraceEnabled(false);
        dataManager.save(settings);
    }

    private void seedDemoUser(String username,
                              String firstName,
                              String rawPassword,
                              EditorialOffice office,
                              MembershipRole membershipRole,
                              List<RoleSpec> jmixRoles) {
        if (!StringUtils.hasText(rawPassword)) {
            LOG.warn(
                    "First-slice seed: skipping user '{}' because no password is configured "
                            + "(editorial.seed.anna-password / editorial.seed.masha-password or "
                            + "EDITORIAL_SEED_ANNA_PASSWORD / EDITORIAL_SEED_MASHA_PASSWORD)",
                    username);
            return;
        }
        User user = findOrCreateUser(username, firstName, rawPassword);
        for (RoleSpec role : jmixRoles) {
            ensureRoleAssignment(user.getUsername(), role.roleCode(), role.roleType());
        }
        ensureMembership(user, office, membershipRole);
    }

    private User findOrCreateUser(String username, String firstName, String rawPassword) {
        Optional<User> existing = dataManager.load(User.class)
                .query("select u from editlab_User u where u.username = :username")
                .parameter("username", username)
                .optional();
        if (existing.isPresent()) {
            return existing.get();
        }
        User user = dataManager.create(User.class);
        user.setUsername(username);
        user.setFirstName(firstName);
        user.setPassword(passwordEncoder.encode(rawPassword));
        user.setActive(true);
        return dataManager.save(user);
    }

    private void ensureMembership(User user, EditorialOffice office, MembershipRole role) {
        boolean exists = dataManager.loadValue(
                        "select count(m) from editlab_Membership m "
                                + "where m.user.id = :userId and m.office.id = :officeId",
                        Long.class)
                .parameter("userId", user.getId())
                .parameter("officeId", office.getId())
                .one() > 0;
        if (exists) {
            return;
        }
        Membership membership = dataManager.create(Membership.class);
        membership.setUser(user);
        membership.setOffice(office);
        membership.setRole(role);
        membership.setActive(true);
        dataManager.save(membership);
    }

    private void ensureRoleAssignment(String username, String roleCode, String roleType) {
        boolean exists = dataManager.loadValue(
                        "select count(r) from sec_RoleAssignmentEntity r "
                                + "where r.username = :username and r.roleCode = :roleCode "
                                + "and r.roleType = :roleType",
                        Long.class)
                .parameter("username", username)
                .parameter("roleCode", roleCode)
                .parameter("roleType", roleType)
                .one() > 0;
        if (exists) {
            return;
        }
        RoleAssignmentEntity assignment = dataManager.create(RoleAssignmentEntity.class);
        assignment.setUsername(username);
        assignment.setRoleCode(roleCode);
        assignment.setRoleType(roleType);
        dataManager.save(assignment);
    }

    private static RoleSpec role(String roleCode, String roleType) {
        return new RoleSpec(roleCode, roleType);
    }

    private record RoleSpec(String roleCode, String roleType) {
    }
}