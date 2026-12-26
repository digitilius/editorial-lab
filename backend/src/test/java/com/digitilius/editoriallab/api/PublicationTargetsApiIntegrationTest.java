// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.PublicationTarget;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.publication.PublicationCredentialsEncryptor;
import com.digitilius.editoriallab.security.EditorRole;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.PkceTestClient;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
class PublicationTargetsApiIntegrationTest {

    private static final String PASSWORD = "secret";

    @Autowired
    DataManager dataManager;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    PublicationCredentialsEncryptor credentialsEncryptor;

    @Value("${local.server.port}")
    int port;

    PkceTestClient client;
    final List<RoleAssignmentEntity> roleAssignments = new ArrayList<>();
    final List<Membership> memberships = new ArrayList<>();
    final List<User> users = new ArrayList<>();
    final List<EditorialOffice> offices = new ArrayList<>();

    User editorUser;
    User authorUser;
    EditorialOffice office;

    @BeforeEach
    void setUp() {
        client = new PkceTestClient(port, objectMapper);
        office = createOffice("Publication targets API", "pub-target-api-" + System.nanoTime());
        editorUser = createEditorApiUser("pub-target-editor");
        authorUser = createApiUser("pub-target-author");
        memberships.add(createMembership(editorUser, office, MembershipRole.EDITOR, true));
        memberships.add(createMembership(authorUser, office, MembershipRole.AUTHOR, true));
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.prepareOfficeTeardown(dataManager, offices);
        users.forEach(user -> {
            User fresh = dataManager.load(User.class).id(user.getId()).optional().orElse(null);
            if (fresh != null) {
                fresh.setDefaultOffice(null);
                dataManager.save(fresh);
            }
        });
        offices.forEach(this::removeOfficeData);
        roleAssignments.forEach(this::removeIgnoringMembershipRule);
        memberships.forEach(this::removeIgnoringMembershipRule);
        users.forEach(this::removeIgnoringMembershipRule);
        offices.forEach(this::removeIgnoringMembershipRule);
    }

    @Test
    void editorCreatesTargetWithoutReturningSecrets() throws Exception {
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        String body = """
                {
                  "adapterType": "wordpress",
                  "targetKey": "main",
                  "endpoint": "https://example.com",
                  "credentials": {
                    "username": "wp-editor",
                    "applicationPassword": "app-secret"
                  },
                  "active": true
                }
                """;
        HttpResponse<String> response = client.postJson(
                "/api/v1/offices/" + office.getId() + "/publication-targets", token, body);
        assertThat(response.statusCode()).isEqualTo(201);
        JsonNode json = objectMapper.readTree(response.body());
        assertThat(json.path("targetKey").asString()).isEqualTo("main");
        assertThat(json.path("adapterType").asString()).isEqualTo("wordpress");
        assertThat(json.has("credentials")).isFalse();
        assertThat(json.has("credentialsEncrypted")).isFalse();

        UUID id = UUID.fromString(json.path("id").asString());
        PublicationTarget stored = dataManager.load(PublicationTarget.class).id(id).one();
        assertThat(stored.getCredentialsEncrypted()).isNotBlank();
        assertThat(credentialsEncryptor.decryptJson(stored.getCredentialsEncrypted()).get("username"))
                .isEqualTo("wp-editor");

        HttpResponse<String> list = client.get(
                "/api/v1/offices/" + office.getId() + "/publication-targets", token);
        assertThat(list.statusCode()).isEqualTo(200);
        JsonNode items = objectMapper.readTree(list.body());
        assertThat(items).hasSize(1);
        assertThat(items.get(0).has("credentials")).isFalse();
    }

    @Test
    void authorCannotCreateTarget() throws Exception {
        String token = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);
        String body = """
                {
                  "adapterType": "wordpress",
                  "targetKey": "x",
                  "endpoint": "https://example.com",
                  "credentials": { "username": "u", "applicationPassword": "p" }
                }
                """;
        HttpResponse<String> response = client.postJson(
                "/api/v1/offices/" + office.getId() + "/publication-targets", token, body);
        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(client.readProblem(response).path("code").asString()).isEqualTo("ROLE_REQUIRED");
    }

    @Test
    void authorCanListTargets() throws Exception {
        saveTarget("listed", true);
        String token = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);
        HttpResponse<String> response = client.get(
                "/api/v1/offices/" + office.getId() + "/publication-targets", token);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(response.body())).hasSize(1);
    }

    @Test
    void duplicateTargetKeyReturns409() throws Exception {
        saveTarget("dup", true);
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        String body = """
                {
                  "adapterType": "wordpress",
                  "targetKey": "dup",
                  "endpoint": "https://example.com",
                  "credentials": { "username": "u", "applicationPassword": "p" }
                }
                """;
        HttpResponse<String> response = client.postJson(
                "/api/v1/offices/" + office.getId() + "/publication-targets", token, body);
        assertThat(response.statusCode()).isEqualTo(409);
    }

    @Test
    void unknownAdapterTypeReturns400() throws Exception {
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        String body = """
                {
                  "adapterType": "unknown-channel",
                  "targetKey": "x",
                  "endpoint": "https://example.com",
                  "credentials": { "username": "u", "applicationPassword": "p" }
                }
                """;
        HttpResponse<String> response = client.postJson(
                "/api/v1/offices/" + office.getId() + "/publication-targets", token, body);
        assertThat(response.statusCode()).isEqualTo(400);
    }

    private PublicationTarget saveTarget(String key, boolean active) {
        PublicationTarget target = dataManager.create(PublicationTarget.class);
        target.setOffice(office);
        target.setAdapterType("wordpress");
        target.setTargetKey(key);
        target.setEndpoint("https://example.com");
        target.setActive(active);
        return dataManager.save(target);
    }

    private EditorialOffice createOffice(String name, String slug) {
        EditorialOffice o = dataManager.create(EditorialOffice.class);
        o.setName(name);
        o.setSlug(slug);
        o = dataManager.save(o);
        offices.add(o);
        return o;
    }

    private User createApiUser(String prefix) {
        User user = dataManager.create(User.class);
        user.setUsername(prefix + "-" + System.nanoTime());
        user.setPassword("{noop}" + PASSWORD);
        user = dataManager.save(user);
        users.add(user);
        assignRole(user.getUsername(), MemberRole.CODE, RoleAssignmentRoleType.RESOURCE);
        assignRole(user.getUsername(), IsolationRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
        return user;
    }

    private User createEditorApiUser(String prefix) {
        User user = createApiUser(prefix);
        assignRole(user.getUsername(), EditorRole.CODE, RoleAssignmentRoleType.RESOURCE);
        return user;
    }

    private void assignRole(String username, String roleCode, String roleType) {
        RoleAssignmentEntity assignment = dataManager.create(RoleAssignmentEntity.class);
        assignment.setUsername(username);
        assignment.setRoleCode(roleCode);
        assignment.setRoleType(roleType);
        roleAssignments.add(dataManager.save(assignment));
    }

    private Membership createMembership(User user, EditorialOffice office, MembershipRole role, boolean active) {
        Membership membership = dataManager.create(Membership.class);
        membership.setUser(user);
        membership.setOffice(office);
        membership.setRole(role);
        membership.setActive(active);
        return dataManager.save(membership);
    }

    private void removeOfficeData(EditorialOffice office) {
        dataManager.load(PublicationTarget.class)
                .query("select t from editlab_PublicationTarget t where t.office.id = :officeId")
                .parameter("officeId", office.getId())
                .list()
                .forEach(this::removeIgnoringMembershipRule);
    }

    private void removeIgnoringMembershipRule(Object entity) {
        if (entity instanceof EditorialOffice o) {
            dataManager.load(EditorialOffice.class)
                    .id(o.getId())
                    .optional()
                    .ifPresent(loaded -> dataManager.save(new SaveContext()
                            .removing(loaded)
                            .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
            return;
        }
        try {
            dataManager.save(new SaveContext()
                    .removing(entity)
                    .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
        } catch (RuntimeException ignored) {
            // Entity may already be removed.
        }
    }
}