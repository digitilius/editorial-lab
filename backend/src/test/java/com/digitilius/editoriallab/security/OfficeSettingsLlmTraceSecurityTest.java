// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.security;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.core.security.AccessDeniedException;
import io.jmix.core.security.SystemAuthenticator;
import io.jmix.core.validation.CustomValidationException;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class OfficeSettingsLlmTraceSecurityTest {

    @Autowired
    DataManager dataManager;

    @Autowired
    SystemAuthenticator systemAuthenticator;

    @Autowired
    JdbcTemplate jdbcTemplate;

    EditorialOffice office;
    OfficeSettings settings;
    User editorUser;
    User adminUser;

    final List<RoleAssignmentEntity> roleAssignments = new ArrayList<>();
    final List<User> users = new ArrayList<>();

    @BeforeEach
    void setUp() {
        office = dataManager.create(EditorialOffice.class);
        office.setName("Llm trace security office");
        office.setSlug("llm-sec-" + System.nanoTime());
        office = dataManager.save(office);

        settings = dataManager.create(OfficeSettings.class);
        settings.setOffice(office);
        settings.setLlmTraceEnabled(false);
        settings.setEnabledChecks("typography");
        settings = dataManager.save(settings);

        editorUser = createUser("editor");
        assignRole(editorUser, MemberRole.CODE, RoleAssignmentRoleType.RESOURCE);
        assignRole(editorUser, EditorRole.CODE, RoleAssignmentRoleType.RESOURCE);
        assignRole(editorUser, IsolationRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
        Membership editorMembership = dataManager.create(Membership.class);
        editorMembership.setOffice(office);
        editorMembership.setUser(editorUser);
        editorMembership.setRole(MembershipRole.EDITOR);
        editorMembership.setActive(true);
        dataManager.save(editorMembership);

        adminUser = createUser("admin-ui");
        assignRole(adminUser, AdminRole.CODE, RoleAssignmentRoleType.RESOURCE);
    }

    @AfterEach
    void tearDown() {
        jdbcTemplate.update("delete from EDITLAB_MEMBERSHIP where OFFICE_ID = ?", office.getId());
        roleAssignments.forEach(dataManager::remove);
        users.forEach(dataManager::remove);
        if (settings != null) {
            dataManager.load(OfficeSettings.class).id(settings.getId()).optional().ifPresent(dataManager::remove);
        }
        if (office != null) {
            dataManager.load(EditorialOffice.class).id(office.getId()).optional().ifPresent(dataManager::remove);
        }
    }

    @Test
    void editorCannotToggleLlmTraceEnabled() {
        assertThatThrownBy(() -> systemAuthenticator.withUser(editorUser.getUsername(), () -> {
            OfficeSettings loaded = dataManager.load(OfficeSettings.class).id(settings.getId()).one();
            loaded.setLlmTraceEnabled(true);
            return dataManager.save(loaded);
        })).isInstanceOfAny(AccessDeniedException.class, CustomValidationException.class);
    }

    @Test
    void editorCanModifyOtherOfficeSettingsFields() {
        OfficeSettings saved = systemAuthenticator.withUser(editorUser.getUsername(), () -> {
            OfficeSettings loaded = dataManager.load(OfficeSettings.class).id(settings.getId()).one();
            loaded.setEnabledChecks("glossary");
            return dataManager.save(loaded);
        });
        assertThat(saved.getEnabledChecks()).isEqualTo("glossary");
        assertThat(saved.getLlmTraceEnabled()).isFalse();
    }

    @Test
    void adminCanToggleLlmTraceEnabled() {
        OfficeSettings saved = systemAuthenticator.withUser(adminUser.getUsername(), () -> {
            OfficeSettings loaded = dataManager.load(OfficeSettings.class).id(settings.getId()).one();
            loaded.setLlmTraceEnabled(true);
            return dataManager.save(loaded);
        });
        assertThat(saved.getLlmTraceEnabled()).isTrue();
    }

    private User createUser(String suffix) {
        User user = dataManager.create(User.class);
        user.setUsername("llm-trace-" + suffix + "-" + System.nanoTime());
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
