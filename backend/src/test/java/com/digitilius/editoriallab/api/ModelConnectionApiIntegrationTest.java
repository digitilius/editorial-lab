// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.ModelConnection;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.security.EditorRole;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.PkceTestClient;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.security.SystemAuthenticator;
import io.jmix.data.PersistenceHints;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
import online.digitilius.llmconnection.entity.LlmConnection;
import online.digitilius.llmconnection.entity.LlmConnectionPurpose;
import online.digitilius.llmconnection.entity.LlmProviders;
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
class ModelConnectionApiIntegrationTest {

    private static final String PASSWORD = "secret";
    private static final String BYOK_SECRET = "sk-byok-integration-test-secret-257";

    @Autowired
    DataManager dataManager;

    @Autowired
    org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    SystemAuthenticator systemAuthenticator;

    @Value("${local.server.port}")
    int port;

    PkceTestClient client;

    final List<RoleAssignmentEntity> roleAssignments = new ArrayList<>();
    final List<Membership> memberships = new ArrayList<>();
    final List<User> users = new ArrayList<>();
    final List<EditorialOffice> offices = new ArrayList<>();
    final List<ModelConnection> modelConnections = new ArrayList<>();
    final List<LlmConnection> llmConnections = new ArrayList<>();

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
        memberships.add(createMembership(authorUser, memberOffice, MembershipRole.AUTHOR, true));

        editorUser.setDefaultOffice(memberOffice);
        editorUser = dataManager.save(editorUser);
    }

    @AfterEach
    void tearDown() {
        for (EditorialOffice cleanupOffice : offices) {
            List<UUID> llmIds = jdbcTemplate.queryForList(
                    "select LLM_CONNECTION_ID from EDITLAB_MODEL_CONNECTION where OFFICE_ID = ?",
                    UUID.class, cleanupOffice.getId());
            jdbcTemplate.update("delete from EDITLAB_MODEL_CONNECTION where OFFICE_ID = ?", cleanupOffice.getId());
            for (UUID llmId : llmIds) {
                jdbcTemplate.update("delete from LLM_MODEL_CONNECTION where ID = ?", llmId);
            }
        }
        TestEventCleanup.prepareOfficeTeardown(dataManager, offices);
        users.forEach(user -> {
            User fresh = dataManager.load(User.class).id(user.getId()).optional().orElse(null);
            if (fresh != null) {
                fresh.setDefaultOffice(null);
                dataManager.save(fresh);
            }
        });
        for (ModelConnection mc : modelConnections) {
            removeModelConnection(mc);
        }
        offices.forEach(this::removeOfficeData);
        systemAuthenticator.runWithSystem(() -> {
            for (LlmConnection llm : llmConnections) {
                if (llm.getId() != null) {
                    dataManager.load(LlmConnection.class).id(llm.getId()).optional().ifPresent(loaded ->
                            dataManager.save(new SaveContext()
                                    .removing(loaded)
                                    .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
                }
            }
        });
        roleAssignments.forEach(this::removeIgnoringMembershipRule);
        memberships.forEach(this::removeIgnoringMembershipRule);
        users.forEach(this::removeIgnoringMembershipRule);
        offices.forEach(this::removeIgnoringMembershipRule);
        modelConnections.clear();
        llmConnections.clear();
    }

    @Test
    void editorPutAndGetRoundTripWithoutLeakingApiKey() throws Exception {
        String editorToken = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        String path = "/api/v1/offices/" + memberOffice.getId() + "/model-connection";
        String putBody = """
                {
                  "provider": "%s",
                  "model": "gpt-4o-mini",
                  "apiKey": "%s",
                  "active": true
                }
                """.formatted(LlmProviders.OPENAI_COMPATIBLE, BYOK_SECRET);

        HttpResponse<String> put = client.putJson(path, editorToken, putBody);
        assertThat(put.statusCode()).isEqualTo(200);
        assertThat(put.body()).doesNotContain(BYOK_SECRET);
        assertThat(put.body()).doesNotContain("\"apiKey\"");
        JsonNode putJson = objectMapper.readTree(put.body());
        assertThat(putJson.path("apiKeyMasked").asString()).isNotBlank();
        assertThat(putJson.path("dataLeavesRussia").asBoolean()).isTrue();

        HttpResponse<String> get = client.get(path, editorToken);
        assertThat(get.statusCode()).isEqualTo(200);
        assertThat(get.body()).doesNotContain(BYOK_SECRET);
        JsonNode getJson = objectMapper.readTree(get.body());
        assertThat(getJson.path("id").asString()).isEqualTo(putJson.path("id").asString());

        HttpResponse<String> putWithoutKey = client.putJson(
                path,
                editorToken,
                """
                        {
                          "provider": "%s",
                          "model": "gpt-4o-mini",
                          "active": true
                        }
                        """.formatted(LlmProviders.OPENAI_COMPATIBLE));
        assertThat(putWithoutKey.statusCode()).isEqualTo(200);
        assertThat(putWithoutKey.body()).doesNotContain(BYOK_SECRET);
    }

    @Test
    void authorCanGetButCannotPut() throws Exception {
        seedOfficeConnection(memberOffice);
        String authorToken = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);
        String path = "/api/v1/offices/" + memberOffice.getId() + "/model-connection";

        HttpResponse<String> get = client.get(path, authorToken);
        assertThat(get.statusCode()).isEqualTo(200);
        assertThat(get.body()).doesNotContain(BYOK_SECRET);

        HttpResponse<String> put = client.putJson(
                path,
                authorToken,
                """
                        {"provider":"%s","model":"gpt-4o-mini","apiKey":"x","active":true}
                        """.formatted(LlmProviders.OPENAI_COMPATIBLE));
        assertThat(put.statusCode()).isEqualTo(403);
        assertThat(client.readProblem(put).path("code").asString()).isEqualTo("ROLE_REQUIRED");
    }

    @Test
    void nonMemberForbiddenOnGetAndPut() throws Exception {
        String authorToken = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);
        String path = "/api/v1/offices/" + otherOffice.getId() + "/model-connection";

        HttpResponse<String> get = client.get(path, authorToken);
        assertThat(get.statusCode()).isEqualTo(403);
        assertThat(client.readProblem(get).path("code").asString()).isEqualTo("NO_MEMBERSHIP");

        HttpResponse<String> put = client.putJson(
                path,
                authorToken,
                """
                        {"provider":"%s","model":"gpt-4o-mini","active":true}
                        """.formatted(LlmProviders.OPENAI_COMPATIBLE));
        assertThat(put.statusCode()).isEqualTo(403);
        assertThat(client.readProblem(put).path("code").asString()).isEqualTo("NO_MEMBERSHIP");
    }

    @Test
    void getReturns404WhenNoActiveConnection() throws Exception {
        String editorToken = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        String path = "/api/v1/offices/" + memberOffice.getId() + "/model-connection";
        HttpResponse<String> get = client.get(path, editorToken);
        assertThat(get.statusCode()).isEqualTo(404);
        assertThat(client.readProblem(get).path("code").asString()).isEqualTo("NOT_FOUND");
    }

    private void seedOfficeConnection(EditorialOffice office) {
        LlmConnection llm = systemAuthenticator.withSystem(() -> {
            LlmConnection created = dataManager.create(LlmConnection.class);
            created.setCode("api-seed-" + System.nanoTime());
            created.setName("API seed");
            created.setEnabled(true);
            created.setProvider(LlmProviders.OPENAI_COMPATIBLE);
            created.setPurpose(LlmConnectionPurpose.CHAT);
            created.setApiKey(BYOK_SECRET);
            created.setChatModel("gpt-4o-mini");
            return dataManager.save(created);
        });
        llmConnections.add(llm);

        ModelConnection mc = dataManager.create(ModelConnection.class);
        mc.setOffice(office);
        mc.setLlmConnection(llm);
        mc.setActive(true);
        modelConnections.add(dataManager.save(mc));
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
        dataManager.load(ModelConnection.class)
                .query("select mc from editlab_ModelConnection mc where mc.office.id = :officeId")
                .parameter("officeId", office.getId())
                .fetchPlan(fp -> fp.add("llmConnection"))
                .list()
                .forEach(mc -> {
                    if (mc.getLlmConnection() != null) {
                        UUID llmId = mc.getLlmConnection().getId();
                        systemAuthenticator.runWithSystem(() ->
                                dataManager.load(LlmConnection.class).id(llmId).optional().ifPresent(llm ->
                                        dataManager.save(new SaveContext()
                                                .removing(llm)
                                                .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true))));
                    }
                    removeIgnoringMembershipRule(mc);
                });
        dataManager.load(com.digitilius.editoriallab.entity.OfficeSettings.class)
                .query("select s from editlab_OfficeSettings s where s.office.id = :officeId")
                .parameter("officeId", office.getId())
                .list()
                .forEach(this::removeIgnoringMembershipRule);
    }

    private void removeModelConnection(ModelConnection mc) {
        if (mc == null || mc.getId() == null) {
            return;
        }
        dataManager.load(ModelConnection.class).id(mc.getId()).optional().ifPresent(loaded ->
                dataManager.save(new SaveContext()
                        .removing(loaded)
                        .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
    }

    private void removeIgnoringMembershipRule(Object entity) {
        if (entity instanceof EditorialOffice officeEntity) {
            dataManager.load(EditorialOffice.class)
                    .id(officeEntity.getId())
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