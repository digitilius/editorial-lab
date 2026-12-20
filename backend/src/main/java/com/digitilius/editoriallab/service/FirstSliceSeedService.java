// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.config.FirstSliceSeedProperties;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EditorialOfficeStatus;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.Prompt;
import com.digitilius.editoriallab.entity.PromptPurpose;
import com.digitilius.editoriallab.entity.PromptStatus;
import com.digitilius.editoriallab.entity.PromptVersion;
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
import org.springframework.util.StringUtils;

import java.time.OffsetDateTime;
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

    public FirstSliceSeedService(DataManager dataManager,
                                 PasswordEncoder passwordEncoder,
                                 FirstSliceSeedProperties properties) {
        this.dataManager = dataManager;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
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
        ensurePlatformPromptCheckStyleStamps();
    }

    private void ensurePlatformPromptCheckStyleStamps() {
        Prompt prompt = dataManager.load(Prompt.class)
                .query("select p from editlab_Prompt p where p.code = :code and p.office is null")
                .parameter("code", "check.style_stamps")
                .optional()
                .orElseGet(() -> {
                    Prompt created = dataManager.create(Prompt.class);
                    created.setCode("check.style_stamps");
                    created.setPurpose(PromptPurpose.CHECK);
                    created.setCheckType(CheckType.STYLE);
                    created.setDescription("Platform prompt for style stamp detection (seed).");
                    return dataManager.save(created);
                });

        boolean hasAnyVersion = dataManager.loadValue(
                        "select count(pv) from editlab_PromptVersion pv where pv.prompt.id = :promptId",
                        Long.class)
                .parameter("promptId", prompt.getId())
                .one() > 0;
        if (hasAnyVersion) {
            return;
        }

        User admin = dataManager.load(User.class)
                .query("select u from editlab_User u where u.username = :username")
                .parameter("username", ADMIN_USERNAME)
                .optional()
                .orElse(null);
        if (admin == null) {
            LOG.warn("First-slice seed: skipping check.style_stamps version because admin user is missing");
            return;
        }

        PromptVersion version = dataManager.create(PromptVersion.class);
        version.setPrompt(prompt);
        version.setNumber(1);
        version.setText("Detect editorial style stamps in the following text:\n\n{{text}}");
        version.setStatus(PromptStatus.APPROVED);
        version.setAuthor(admin);
        version.setApprovedAt(OffsetDateTime.now());
        dataManager.save(version);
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