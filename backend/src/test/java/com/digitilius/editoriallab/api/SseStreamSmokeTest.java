// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.security.EditorRole;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.security.OwnArticlesRole;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.PkceTestClient;
import com.digitilius.editoriallab.test_support.SseTestClient;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import com.digitilius.editoriallab.test_support.TestMembershipCleanup;
import io.jmix.core.DataManager;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
class SseStreamSmokeTest {

    private static final String PASSWORD = "secret";

    @Autowired
    DataManager dataManager;

    @Autowired
    ObjectMapper objectMapper;

    @Value("${local.server.port}")
    int port;

    PkceTestClient client;

    final List<Object> memberships = new ArrayList<>();
    final List<Object> roleAssignments = new ArrayList<>();

    EditorialOffice office;
    User editor;

    @BeforeEach
    void setUp() {
        client = new PkceTestClient(port, objectMapper);
        office = saveOffice("sse-smoke");
        editor = saveUser("sse-smoke-editor");
        memberships.add(saveMembership(editor, office, MembershipRole.EDITOR));
        grantEditorRoles(editor);
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.prepareOfficeTeardown(dataManager, List.of(office));
        roleAssignments.forEach(entity -> TestMembershipCleanup.removeIgnoringMembershipRule(dataManager, entity));
        memberships.forEach(entity -> TestMembershipCleanup.removeIgnoringMembershipRule(dataManager, entity));
        TestMembershipCleanup.removeIgnoringMembershipRule(dataManager, editor);
        TestMembershipCleanup.removeIgnoringMembershipRule(dataManager, office);
    }

    @Test
    void unauthenticatedStreamReturns401ProblemJson() throws Exception {
        HttpResponse<String> response = client.get("/api/v1/events", null);
        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.headers().firstValue("Content-Type").orElse(""))
                .contains(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        JsonNode problem = objectMapper.readTree(response.body());
        assertThat(problem.path("code").asString()).isEqualTo("UNAUTHENTICATED");
    }

    @Test
    void authenticatedStreamSendsConnectedComment() throws Exception {
        String token = client.obtainAccessToken(editor.getUsername(), PASSWORD);
        try (SseTestClient stream = SseTestClient.connect(port, "/api/v1/events", token)) {
            assertThat(stream.status()).isEqualTo(200);
            assertThat(stream.nextComment("connected", 10_000)).isNotNull();
        }
    }

    private EditorialOffice saveOffice(String suffix) {
        EditorialOffice entity = dataManager.create(EditorialOffice.class);
        entity.setName("SSE smoke " + suffix);
        entity.setSlug("sse-smoke-" + suffix + "-" + System.nanoTime());
        EditorialOffice saved = dataManager.save(entity);
        return saved;
    }

    private User saveUser(String prefix) {
        User user = dataManager.create(User.class);
        user.setUsername(prefix + "-" + System.nanoTime());
        user.setPassword("{noop}" + PASSWORD);
        User saved = dataManager.save(user);
        return saved;
    }

    private Membership saveMembership(User user, EditorialOffice savedOffice, MembershipRole role) {
        Membership membership = dataManager.create(Membership.class);
        membership.setUser(user);
        membership.setOffice(savedOffice);
        membership.setRole(role);
        membership.setActive(true);
        return dataManager.save(membership);
    }

    private void grantEditorRoles(User user) {
        assignRole(user, MemberRole.CODE, RoleAssignmentRoleType.RESOURCE);
        assignRole(user, IsolationRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
        assignRole(user, OwnArticlesRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
        assignRole(user, EditorRole.CODE, RoleAssignmentRoleType.RESOURCE);
    }

    private void assignRole(User user, String roleCode, String roleType) {
        RoleAssignmentEntity assignment = dataManager.create(RoleAssignmentEntity.class);
        assignment.setUsername(user.getUsername());
        assignment.setRoleCode(roleCode);
        assignment.setRoleType(roleType);
        roleAssignments.add(dataManager.save(assignment));
    }
}