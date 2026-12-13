// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.security.EditorRole;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import com.digitilius.editoriallab.test_support.PkceTestClient;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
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

import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
class ApiV1IntegrationTest {

    private static final String PASSWORD = "secret";

    @Autowired
    DataManager dataManager;

    @Autowired
    ObjectMapper objectMapper;

    @Value("${local.server.port}")
    int port;

    PkceTestClient client;

    final List<RoleAssignmentEntity> roleAssignments = new ArrayList<>();
    final List<Membership> memberships = new ArrayList<>();
    final List<User> users = new ArrayList<>();
    final List<EditorialOffice> offices = new ArrayList<>();

    User editorUser;
    User authorUser;
    EditorialOffice memberOffice;
    EditorialOffice otherOffice;

    @BeforeEach
    void setUp() {
        client = new PkceTestClient(port, objectMapper);

        memberOffice = createOffice("Member office", "member-office");
        otherOffice = createOffice("Other office", "other-office");

        editorUser = createEditorApiUser("editor");
        authorUser = createApiUser("author");

        memberships.add(createMembership(editorUser, memberOffice, MembershipRole.EDITOR, true));
        memberships.add(createMembership(editorUser, otherOffice, MembershipRole.EDITOR, true));
        memberships.add(createMembership(authorUser, memberOffice, MembershipRole.AUTHOR, true));

        editorUser.setDefaultOffice(memberOffice);
        editorUser = dataManager.save(editorUser);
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
    void getMeReturnsProfileMembershipsAndDefaultOffice() throws Exception {
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);

        HttpResponse<String> response = client.get("/api/v1/me", token);
        assertThat(response.statusCode()).isEqualTo(200);

        JsonNode body = objectMapper.readTree(response.body());
        assertThat(body.path("id").asString()).isEqualTo(editorUser.getId().toString());
        assertThat(body.path("username").asString()).isEqualTo(editorUser.getUsername());
        assertThat(body.path("defaultOffice").asString()).isEqualTo(memberOffice.getId().toString());
        assertThat(body.path("memberships")).hasSize(2);
    }

    @Test
    void patchMeChangesDefaultOfficeAndRejectsForeignOffice() throws Exception {
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);

        HttpResponse<String> ok = client.patchJson(
                "/api/v1/me",
                token,
                "{\"defaultOffice\":\"" + otherOffice.getId() + "\"}");
        assertThat(ok.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(ok.body()).path("defaultOffice").asString())
                .isEqualTo(otherOffice.getId().toString());

        UUID foreignOfficeId = UUID.randomUUID();
        HttpResponse<String> forbidden = client.patchJson(
                "/api/v1/me",
                token,
                "{\"defaultOffice\":\"" + foreignOfficeId + "\"}");
        assertThat(forbidden.statusCode()).isEqualTo(403);
        JsonNode problem = client.readProblem(forbidden);
        assertThat(problem.path("code").asString()).isEqualTo("NO_MEMBERSHIP");
        assertThat(forbidden.headers().firstValue("Content-Type"))
                .hasValueSatisfying(value -> assertThat(value).contains("application/problem+json"));
    }

    @Test
    void officeAccessRequiresMembershipAndEditorRoleForWrites() throws Exception {
        String authorToken = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);
        String editorToken = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);

        HttpResponse<String> noMembershipSettings = client.get(
                "/api/v1/offices/" + otherOffice.getId() + "/settings",
                authorToken);
        assertThat(noMembershipSettings.statusCode()).isEqualTo(403);
        assertThat(client.readProblem(noMembershipSettings).path("code").asString()).isEqualTo("NO_MEMBERSHIP");

        HttpResponse<String> noMembershipDictionaries = client.get(
                "/api/v1/offices/" + otherOffice.getId() + "/dictionaries",
                authorToken);
        assertThat(noMembershipDictionaries.statusCode()).isEqualTo(403);
        assertThat(client.readProblem(noMembershipDictionaries).path("code").asString()).isEqualTo("NO_MEMBERSHIP");

        String settingsBody = "{\"enabledChecks\":[\"typography\",\"style\"]}";
        HttpResponse<String> authorPutSettings = client.putJson(
                "/api/v1/offices/" + memberOffice.getId() + "/settings",
                authorToken,
                settingsBody);
        assertThat(authorPutSettings.statusCode()).isEqualTo(403);
        assertThat(client.readProblem(authorPutSettings).path("code").asString()).isEqualTo("ROLE_REQUIRED");

        HttpResponse<String> editorPutSettings = client.putJson(
                "/api/v1/offices/" + memberOffice.getId() + "/settings",
                editorToken,
                settingsBody);
        assertThat(editorPutSettings.statusCode()).isEqualTo(200);

        String dictionaryBody = "{\"kind\":\"glossary\",\"name\":\"Main glossary\"}";
        HttpResponse<String> authorCreateDictionary = client.postJson(
                "/api/v1/offices/" + memberOffice.getId() + "/dictionaries",
                authorToken,
                dictionaryBody);
        assertThat(authorCreateDictionary.statusCode()).isEqualTo(403);
        assertThat(client.readProblem(authorCreateDictionary).path("code").asString()).isEqualTo("ROLE_REQUIRED");

        HttpResponse<String> editorCreateDictionary = client.postJson(
                "/api/v1/offices/" + memberOffice.getId() + "/dictionaries",
                editorToken,
                dictionaryBody);
        assertThat(editorCreateDictionary.statusCode()).isEqualTo(201);
        UUID dictionaryId = UUID.fromString(
                objectMapper.readTree(editorCreateDictionary.body()).path("id").asString());

        String entryBody = "{\"term\":\"foo\",\"variants\":[\"bar\"]}";
        HttpResponse<String> authorCreateEntry = client.postJson(
                "/api/v1/offices/" + memberOffice.getId() + "/dictionaries/" + dictionaryId + "/entries",
                authorToken,
                entryBody);
        assertThat(authorCreateEntry.statusCode()).isEqualTo(403);
        assertThat(client.readProblem(authorCreateEntry).path("code").asString()).isEqualTo("ROLE_REQUIRED");

        HttpResponse<String> editorCreateEntry = client.postJson(
                "/api/v1/offices/" + memberOffice.getId() + "/dictionaries/" + dictionaryId + "/entries",
                editorToken,
                entryBody);
        assertThat(editorCreateEntry.statusCode()).isEqualTo(201);
        UUID entryId = UUID.fromString(
                objectMapper.readTree(editorCreateEntry.body()).path("id").asString());

        DictionaryEntry storedEntry = dataManager.load(DictionaryEntry.class).id(entryId).one();
        assertThat(storedEntry.getOffice().getId()).isEqualTo(memberOffice.getId());

        HttpResponse<String> editorPatchEntry = client.patchJson(
                "/api/v1/offices/" + memberOffice.getId() + "/dictionaries/" + dictionaryId + "/entries/" + entryId,
                editorToken,
                "{\"term\":\"baz\"}");
        assertThat(editorPatchEntry.statusCode()).isEqualTo(200);

        DictionaryEntry patchedEntry = dataManager.load(DictionaryEntry.class).id(entryId).one();
        assertThat(patchedEntry.getOffice().getId()).isEqualTo(memberOffice.getId());
        assertThat(patchedEntry.getTerm()).isEqualTo("baz");
    }

    @Test
    void unimplementedOfficeUsageReturns501ProblemJson() throws Exception {
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);

        HttpResponse<String> response = client.get(
                "/api/v1/offices/" + memberOffice.getId() + "/usage",
                token);
        assertThat(response.statusCode()).isEqualTo(501);
        JsonNode problem = client.readProblem(response);
        assertThat(problem.path("title").asString()).isEqualTo("Not Implemented");
        assertThat(problem.path("detail").asString()).contains("getUsage");
        assertThat(problem.path("code").asString()).isEqualTo("NOT_IMPLEMENTED");
        assertThat(response.headers().firstValue("Content-Type"))
                .hasValueSatisfying(value -> assertThat(value).contains("application/problem+json"));
    }

    @Test
    void unauthenticatedRequestsReturnProblemJson() throws Exception {
        HttpResponse<String> response = client.get("/api/v1/me", null);
        assertThat(response.statusCode()).isEqualTo(401);
        JsonNode problem = client.readProblem(response);
        assertThat(problem.path("code").asString())
                .as("401 response body: %s", response.body())
                .isEqualTo("UNAUTHENTICATED");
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

    private EditorialOffice createOffice(String name, String slugSuffix) {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName(name);
        office.setSlug(slugSuffix + "-" + System.nanoTime());
        office = dataManager.save(office);
        offices.add(office);
        return office;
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
        dataManager.load(DictionaryEntry.class)
                .query("select e from editlab_DictionaryEntry e where e.office.id = :officeId")
                .parameter("officeId", office.getId())
                .list()
                .forEach(this::removeIgnoringMembershipRule);
        dataManager.load(Dictionary.class)
                .query("select d from editlab_Dictionary d where d.office.id = :officeId")
                .parameter("officeId", office.getId())
                .list()
                .forEach(this::removeIgnoringMembershipRule);
        dataManager.load(OfficeSettings.class)
                .query("select s from editlab_OfficeSettings s where s.office.id = :officeId")
                .parameter("officeId", office.getId())
                .list()
                .forEach(this::removeIgnoringMembershipRule);
    }

    private void removeIgnoringMembershipRule(Object entity) {
        if (entity instanceof EditorialOffice) {
            dataManager.load(EditorialOffice.class)
                    .id(((EditorialOffice) entity).getId())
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
            // The entity may have already been removed by the test itself.
        }
    }
}