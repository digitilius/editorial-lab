// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.DictionaryEntryStatus;
import com.digitilius.editoriallab.entity.DictionaryKind;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.OfficeProcess;
import com.digitilius.editoriallab.entity.OfficeProcessTrigger;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.WorkSubjectType;
import com.digitilius.editoriallab.process.GlossaryTermApprovalProcess;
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
class GlossaryDecisionsApiIntegrationTest {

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
    EditorialOffice office;
    Dictionary dictionary;
    DictionaryEntry pendingEntry;

    @BeforeEach
    void setUp() {
        client = new PkceTestClient(port, objectMapper);
        office = createOffice("Glossary API office", "glossary-api-" + System.nanoTime());
        editorUser = createEditorApiUser("glossary-editor");
        authorUser = createApiUser("glossary-author");
        memberships.add(createMembership(editorUser, office, MembershipRole.EDITOR, true));
        memberships.add(createMembership(authorUser, office, MembershipRole.AUTHOR, true));

        dictionary = dataManager.create(Dictionary.class);
        dictionary.setOffice(office);
        dictionary.setKind(DictionaryKind.GLOSSARY);
        dictionary.setName("Glossary");
        dictionary = dataManager.save(dictionary);

        pendingEntry = dataManager.create(DictionaryEntry.class);
        pendingEntry.setDictionary(dictionary);
        pendingEntry.setOffice(office);
        pendingEntry.setTerm("PendingTerm");
        pendingEntry.setStatus(DictionaryEntryStatus.PENDING_REVIEW);
        pendingEntry = dataManager.save(pendingEntry);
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
    void directApproveWritesJournalAndSetsApproved() throws Exception {
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        String body = "{\"entryId\":\"" + pendingEntry.getId() + "\",\"decision\":\"approve\",\"rationale\":\"ok\"}";
        HttpResponse<String> response = client.postJson(
                "/api/v1/offices/" + office.getId() + "/glossary-decisions", token, body);
        assertThat(response.statusCode()).isEqualTo(201);
        JsonNode json = objectMapper.readTree(response.body());
        assertThat(json.path("decision").asString()).isEqualTo("approve");
        assertThat(json.path("entryId").asString()).isEqualTo(pendingEntry.getId().toString());

        DictionaryEntry reloaded = dataManager.load(DictionaryEntry.class).id(pendingEntry.getId()).one();
        assertThat(reloaded.getStatus()).isEqualTo(DictionaryEntryStatus.APPROVED);

        long decisions = dataManager.loadValue(
                        "select count(d) from editlab_GlossaryDecision d where d.entry.id = :entryId",
                        Long.class)
                .parameter("entryId", pendingEntry.getId())
                .one();
        assertThat(decisions).isEqualTo(1);
    }

    @Test
    void authorCannotCreateDecision() throws Exception {
        String token = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);
        String body = "{\"entryId\":\"" + pendingEntry.getId() + "\",\"decision\":\"reject\"}";
        HttpResponse<String> response = client.postJson(
                "/api/v1/offices/" + office.getId() + "/glossary-decisions", token, body);
        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(client.readProblem(response).path("code").asString()).isEqualTo("ROLE_REQUIRED");
    }

    @Test
    void approvedEntryReturns409() throws Exception {
        pendingEntry.setStatus(DictionaryEntryStatus.APPROVED);
        dataManager.save(pendingEntry);
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        String body = "{\"entryId\":\"" + pendingEntry.getId() + "\",\"decision\":\"approve\"}";
        HttpResponse<String> response = client.postJson(
                "/api/v1/offices/" + office.getId() + "/glossary-decisions", token, body);
        assertThat(response.statusCode()).isEqualTo(409);
    }

    @Test
    void patchStatusExposedOnEntries() throws Exception {
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        HttpResponse<String> list = client.get(
                "/api/v1/offices/" + office.getId() + "/dictionaries/" + dictionary.getId() + "/entries",
                token);
        assertThat(list.statusCode()).isEqualTo(200);
        JsonNode entries = objectMapper.readTree(list.body());
        assertThat(entries.get(0).path("status").asString()).isEqualTo("PENDING_REVIEW");
    }

  @Test
    void activeBpmnBlocksDirectPostAndPatchBypass() throws Exception {
        OfficeProcess op = dataManager.create(OfficeProcess.class);
        op.setOffice(office);
        op.setProcessKey(GlossaryTermApprovalProcess.PROCESS_KEY);
        op.setSubjectType(WorkSubjectType.GLOSSARY_ENTRY);
        op.setTriggerType(OfficeProcessTrigger.MANUAL);
        op.setActive(true);
        dataManager.save(op);

        DictionaryEntry fresh = dataManager.create(DictionaryEntry.class);
        fresh.setDictionary(dictionary);
        fresh.setOffice(office);
        fresh.setTerm("BpmnTerm");
        fresh.setStatus(DictionaryEntryStatus.PENDING_REVIEW);
        fresh = dataManager.save(fresh);

        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        String body = "{\"entryId\":\"" + fresh.getId() + "\",\"decision\":\"approve\"}";
        HttpResponse<String> response = client.postJson(
                "/api/v1/offices/" + office.getId() + "/glossary-decisions", token, body);
        assertThat(response.statusCode()).isIn(409, 503);

        HttpResponse<String> patch = client.patchJson(
                "/api/v1/offices/" + office.getId() + "/dictionaries/" + dictionary.getId() + "/entries/"
                        + fresh.getId(),
                token,
                "{\"term\":\"BpmnTerm\",\"status\":\"APPROVED\"}");
        assertThat(patch.statusCode()).isEqualTo(409);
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
        dataManager.load(com.digitilius.editoriallab.entity.GlossaryDecision.class)
                .query("select d from editlab_GlossaryDecision d where d.office.id = :officeId")
                .parameter("officeId", office.getId())
                .list()
                .forEach(this::removeIgnoringMembershipRule);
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
        dataManager.load(OfficeProcess.class)
                .query("select op from editlab_OfficeProcess op where op.office.id = :officeId")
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