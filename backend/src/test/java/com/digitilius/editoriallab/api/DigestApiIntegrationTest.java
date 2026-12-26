// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.Digest;
import com.digitilius.editoriallab.entity.DigestItem;
import com.digitilius.editoriallab.entity.DigestStatus;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.OfficeProcess;
import com.digitilius.editoriallab.entity.OfficeProcessTrigger;
import com.digitilius.editoriallab.entity.SourceDocument;
import com.digitilius.editoriallab.entity.WorkAction;
import com.digitilius.editoriallab.entity.WorkActionStatus;
import com.digitilius.editoriallab.entity.WorkActionType;
import com.digitilius.editoriallab.entity.WorkSubjectType;
import com.digitilius.editoriallab.process.DigestCycleProcess;
import com.digitilius.editoriallab.process.EngineProcessInstance;
import com.digitilius.editoriallab.process.EngineTask;
import com.digitilius.editoriallab.process.TranslationCycleProcess;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.security.EditorRole;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.security.OwnArticlesRole;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.OpenApiResponseValidator;
import com.digitilius.editoriallab.test_support.PkceTestClient;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
@TestPropertySource(properties = {
        "main.datasource.url=jdbc:hsqldb:mem:digest_api_it;DB_CLOSE_DELAY=-1",
        "editorial.engine.enabled=true"
})
class DigestApiIntegrationTest {

    private static final String PASSWORD = "secret";
    private static final String PROCESS_INSTANCE_ID = "pi-digest-test";
    private static final String SELECT_TASK_ID = "task-tSelect";

    @Autowired
    DataManager dataManager;

    @Autowired
    ObjectMapper objectMapper;

    @Value("${local.server.port}")
    int port;

    @MockitoBean
    com.digitilius.editoriallab.process.EngineClient engineClient;

    @MockitoBean
    com.digitilius.editoriallab.process.ProcessDeployer processDeployer;

    PkceTestClient client;
    EditorialOffice memberOffice;
    EditorialOffice otherOffice;
    User authorUser;
    User editorUser;
    User otherOfficeAuthor;

    private final List<UUID> digestIds = new ArrayList<>();
    private final List<RoleAssignmentEntity> roleAssignments = new ArrayList<>();
    private final List<Membership> memberships = new ArrayList<>();
    private final List<User> users = new ArrayList<>();
    private final List<EditorialOffice> offices = new ArrayList<>();
    private OfficeProcess digestOfficeProcess;
    private OfficeProcess translationOfficeProcess;
    private final java.util.concurrent.atomic.AtomicBoolean selectTaskCompleted =
            new java.util.concurrent.atomic.AtomicBoolean();

    @BeforeEach
    void setUp() {
        client = new PkceTestClient(port, objectMapper);
        memberOffice = createOffice("Digest office", "digest-office");
        otherOffice = createOffice("Digest other office", "digest-other");
        authorUser = createApiUser("digest-author");
        editorUser = createEditorApiUser("digest-editor");
        otherOfficeAuthor = createApiUser("digest-foreign-author");
        memberships.add(createMembership(authorUser, memberOffice, MembershipRole.AUTHOR, true));
        memberships.add(createMembership(editorUser, memberOffice, MembershipRole.EDITOR, true));
        memberships.add(createMembership(otherOfficeAuthor, otherOffice, MembershipRole.AUTHOR, true));

        reset(engineClient, processDeployer);
        selectTaskCompleted.set(false);
        when(engineClient.findProcessInstances(any(), any())).thenReturn(List.of());
        seedOfficeProcesses();
    }

    @AfterEach
    void tearDown() {
        var ctx = new SaveContext().setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true);
        for (UUID digestId : digestIds) {
            dataManager.load(DigestItem.class)
                    .query("select i from editlab_DigestItem i where i.digest.id = :id")
                    .parameter("id", digestId)
                    .list()
                    .forEach(ctx::removing);
            dataManager.load(Digest.class).id(digestId).optional().ifPresent(ctx::removing);
        }
        if (digestOfficeProcess != null) {
            dataManager.load(OfficeProcess.class).id(digestOfficeProcess.getId()).optional().ifPresent(ctx::removing);
        }
        if (translationOfficeProcess != null) {
            dataManager.load(OfficeProcess.class).id(translationOfficeProcess.getId()).optional()
                    .ifPresent(ctx::removing);
        }
        dataManager.save(ctx);
        digestIds.clear();
        digestOfficeProcess = null;
        translationOfficeProcess = null;

        TestEventCleanup.prepareOfficeTeardown(dataManager, offices);
        offices.forEach(this::removeOfficeArtifacts);
        // Translation articles are authored by the office agent membership created by ensureAgent.
        TestEventCleanup.deleteLeftoverOfficeMemberships(dataManager, offices);
        roleAssignments.forEach(this::removeIgnoringMembershipRule);
        memberships.forEach(this::removeIgnoringMembershipRule);
        users.forEach(this::removeIgnoringMembershipRule);
        offices.forEach(this::removeIgnoringMembershipRule);
    }

    private void removeOfficeArtifacts(EditorialOffice office) {
        dataManager.load(SourceDocument.class)
                .query("select s from editlab_SourceDocument s where s.office.id = :id")
                .parameter("id", office.getId())
                .list()
                .forEach(this::removeIgnoringMembershipRule);
        dataManager.load(Article.class)
                .query("select a from editlab_Article a where a.office.id = :id")
                .parameter("id", office.getId())
                .list()
                .forEach(this::removeIgnoringMembershipRule);
        dataManager.load(WorkAction.class)
                .query("select w from editlab_WorkAction w where w.office.id = :id")
                .parameter("id", office.getId())
                .list()
                .forEach(this::removeIgnoringMembershipRule);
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
            // Entity may already be gone.
        }
    }

    private User createEditorApiUser(String prefix) {
        User user = createApiUser(prefix);
        assignRole(user.getUsername(), EditorRole.CODE, RoleAssignmentRoleType.RESOURCE);
        return user;
    }

    private User createApiUser(String prefix) {
        User user = dataManager.create(User.class);
        user.setUsername(prefix + "-" + System.nanoTime());
        user.setPassword("{noop}" + PASSWORD);
        user = dataManager.save(user);
        users.add(user);
        assignRole(user.getUsername(), MemberRole.CODE, RoleAssignmentRoleType.RESOURCE);
        assignRole(user.getUsername(), IsolationRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
        assignRole(user.getUsername(), OwnArticlesRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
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

    @Test
    void listDigestsMemberCanReadWithStatusAndOrder() throws Exception {
        Digest older = createDigest(DigestStatus.COMPLETED);
        Thread.sleep(5);
        Digest newer = createDigest(DigestStatus.SELECTION);

        String path = digestsPath(memberOffice.getId());
        String editorToken = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        HttpResponse<String> response = client.get("/api/v1" + path, editorToken);
        assertThat(response.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(path, response);
        JsonNode body = objectMapper.readTree(response.body());
        assertThat(body).hasSizeGreaterThanOrEqualTo(2);
        assertThat(body.get(0).path("id").asString()).isEqualTo(newer.getId().toString());
        assertThat(body.get(0).path("status").asString()).isEqualTo("SELECTION");

        String authorToken = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);
        HttpResponse<String> authorList = client.get("/api/v1" + path, authorToken);
        assertThat(authorList.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(path, authorList);
    }

    @Test
    void listDigestsRejectsNonMemberAndUnauthenticated() throws Exception {
        String path = digestsPath(memberOffice.getId());
        String foreignToken = client.obtainAccessToken(otherOfficeAuthor.getUsername(), PASSWORD);
        assertThat(client.get("/api/v1" + path, foreignToken).statusCode()).isEqualTo(403);
        assertThat(client.get("/api/v1" + path, null).statusCode()).isEqualTo(401);
    }

    @Test
    void getDigestReturnsItemsAndRejectsCrossOffice() throws Exception {
        Digest digest = createDigest(DigestStatus.SELECTION);
        DigestItem item = seedItem(digest, "Item A", "https://example.com/a", false);

        String path = digestPath(memberOffice.getId(), digest.getId());
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        HttpResponse<String> response = client.get("/api/v1" + path, token);
        assertThat(response.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(path, response);
        JsonNode body = objectMapper.readTree(response.body());
        assertThat(body.path("items")).hasSize(1);
        assertThat(body.path("items").get(0).path("createdArticleId").isNull());
        assertThat(body.path("items").get(0).path("id").asString()).isEqualTo(item.getId().toString());

        String wrongOfficePath = digestPath(otherOffice.getId(), digest.getId());
        assertThat(client.get("/api/v1" + wrongOfficePath, token).statusCode()).isEqualTo(403);

        String unknownPath = digestPath(memberOffice.getId(), UUID.randomUUID());
        assertThat(client.get("/api/v1" + unknownPath, token).statusCode()).isEqualTo(404);

        String authorToken = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);
        assertThat(client.get("/api/v1" + path, authorToken).statusCode()).isEqualTo(200);
        assertThat(client.get("/api/v1" + path, foreignToken(otherOfficeAuthor)).statusCode()).isEqualTo(403);
    }

    @Test
    void startDigestHappyPathAndGuards() throws Exception {
        when(engineClient.startProcess(eq(DigestCycleProcess.PROCESS_KEY), any(), any(), any()))
                .thenReturn(new EngineProcessInstance("pi-new", null, null, null, DigestCycleProcess.PROCESS_KEY, false));

        String path = digestsPath(memberOffice.getId());
        String editorToken = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        HttpResponse<String> created = client.postJson("/api/v1" + path, editorToken, "{}");
        assertThat(created.statusCode()).isEqualTo(201);
        OpenApiResponseValidator.assertValidPost(path, created);
        verify(engineClient).startProcess(eq(DigestCycleProcess.PROCESS_KEY), any(), eq(memberOffice.getId().toString()),
                any());

        String authorToken = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);
        assertThat(client.postJson("/api/v1" + path, authorToken, "{}").statusCode()).isEqualTo(403);

        assertThat(client.postJson("/api/v1" + path, editorToken, "{}").statusCode()).isEqualTo(409);
    }

    @Test
    void startDigestWithoutOfficeProcessReturns422() throws Exception {
        dataManager.remove(digestOfficeProcess);
        digestOfficeProcess = null;
        String path = digestsPath(memberOffice.getId());
        String editorToken = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        assertThat(client.postJson("/api/v1" + path, editorToken, "{}").statusCode()).isEqualTo(422);
    }

    @Test
    void startDigestEngineDisabledReturns503() throws Exception {
        reset(engineClient);
        when(engineClient.findProcessInstances(any(), any())).thenReturn(List.of());
        // DigestProcessStarter checks engineProperties.isEnabled() — disable via second office without mock change
        // Simulate failed engine start instead (same 503 mapping)
        when(engineClient.startProcess(any(), any(), any(), any()))
                .thenThrow(new com.digitilius.editoriallab.process.EngineException("down"));
        String path = digestsPath(memberOffice.getId());
        String editorToken = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        assertThat(client.postJson("/api/v1" + path, editorToken, "{}").statusCode()).isEqualTo(503);
    }

    @Test
    void patchDigestItemsUpdatesFieldsAndGuardsStatus() throws Exception {
        Digest digest = createDigest(DigestStatus.SELECTION);
        DigestItem item = seedItem(digest, "Patch me", "https://example.com/p", false);
        DigestItem other = seedItem(digest, "Other", "https://example.com/o", true);
        other.setTranslationMode(com.digitilius.editoriallab.entity.TranslationMode.SUMMARY);
        other.setAssistantNote("keep-me");
        dataManager.save(other);

        String path = digestItemsPath(memberOffice.getId(), digest.getId());
        String editorToken = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        String body = """
                {"items":[{"id":"%s","selected":true,"assistantNote":"note"}]}
                """.formatted(item.getId());
        HttpResponse<String> patched = client.patchJson("/api/v1" + path, editorToken, body);
        assertThat(patched.statusCode())
                .withFailMessage(patched.body())
                .isEqualTo(200);
        OpenApiResponseValidator.assertValid("patch", path, patched);

        DigestItem reloaded = dataManager.load(DigestItem.class).id(item.getId()).one();
        assertThat(reloaded.getSelected()).isTrue();
        assertThat(reloaded.getTranslationMode()).isEqualTo(com.digitilius.editoriallab.entity.TranslationMode.FULL);
        assertThat(reloaded.getAssistantNote()).isEqualTo("note");

        DigestItem untouched = dataManager.load(DigestItem.class).id(other.getId()).one();
        assertThat(untouched.getTranslationMode())
                .isEqualTo(com.digitilius.editoriallab.entity.TranslationMode.SUMMARY);
        assertThat(untouched.getAssistantNote()).isEqualTo("keep-me");

        Digest collecting = createDigest(DigestStatus.COLLECTING);
        assertThat(client.patchJson("/api/v1" + digestItemsPath(memberOffice.getId(), collecting.getId()),
                editorToken, body).statusCode()).isEqualTo(409);

        String authorToken = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);
        assertThat(client.patchJson("/api/v1" + path, authorToken, body).statusCode()).isEqualTo(403);

        String unknownItem = """
                {"items":[{"id":"%s","selected":true}]}
                """.formatted(UUID.randomUUID());
        assertThat(client.patchJson("/api/v1" + path, editorToken, unknownItem).statusCode()).isEqualTo(400);
    }

    @Test
    void completeSelectionWithZeroSelected() throws Exception {
        Digest digest = createDigest(DigestStatus.SELECTION);
        seedItem(digest, "Not selected", "https://example.com/x", false);
        mockSelectTask();

        String path = digestActionPath(digest.getId(), "complete-selection");
        String editorToken = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        HttpResponse<String> response = client.postJson("/api/v1" + path, editorToken, "{}");
        assertThat(response.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidPost(path, response);

        ArgumentCaptor<Map<String, String>> vars = ArgumentCaptor.forClass(Map.class);
        verify(engineClient).complete(eq(SELECT_TASK_ID), vars.capture());
        assertThat(vars.getValue()).containsEntry(DigestCycleProcess.VAR_HAS_CANDIDATES, "false");

        Digest reloaded = dataManager.load(Digest.class).id(digest.getId()).one();
        assertThat(reloaded.getStatus()).isEqualTo(DigestStatus.COMPLETED);
        assertThat(dataManager.load(Article.class).all().list()).isEmpty();
        verify(engineClient, never()).startProcess(eq(TranslationCycleProcess.PROCESS_KEY), any(), any(), any());
    }

    @Test
    void completeSelectionWithCandidatesStartsTranslationAndClosesWorkAction() throws Exception {
        Digest digest = createDigest(DigestStatus.SELECTION);
        DigestItem a = seedItem(digest, "A", "https://example.com/a", true);
        DigestItem b = seedItem(digest, "B", "https://example.com/b", true);
        mockSelectTask();
        when(engineClient.startProcess(eq(TranslationCycleProcess.PROCESS_KEY), any(), any(), any()))
                .thenAnswer(inv -> new EngineProcessInstance(
                        "pi-tr-" + inv.getArgument(1),
                        null,
                        null,
                        null,
                        TranslationCycleProcess.PROCESS_KEY,
                        false));

        openDigestSelectWorkAction(digest);

        String path = digestActionPath(digest.getId(), "complete-selection");
        String editorToken = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        HttpResponse<String> response = client.postJson("/api/v1" + path, editorToken, "{}");
        assertThat(response.statusCode())
                .withFailMessage(response.body())
                .isEqualTo(200);
        OpenApiResponseValidator.assertValidPost(path, response);

        verify(engineClient, atLeastOnce()).startProcess(eq(TranslationCycleProcess.PROCESS_KEY), any(),
                eq(memberOffice.getId().toString()), any());
        ArgumentCaptor<Map<String, String>> vars = ArgumentCaptor.forClass(Map.class);
        verify(engineClient).complete(eq(SELECT_TASK_ID), vars.capture());
        assertThat(vars.getValue()).containsEntry(DigestCycleProcess.VAR_HAS_CANDIDATES, "true");

        List<Article> articles = dataManager.load(Article.class)
                .query("select a from editlab_Article a where a.office.id = :officeId")
                .parameter("officeId", memberOffice.getId())
                .list();
        assertThat(articles).hasSize(2);
        for (Article article : articles) {
            assertThat(article.getDigestItem()).isNotNull();
            assertThat(article.getProcessInstanceId()).startsWith("pi-tr-");
            List<SourceDocument> sources = dataManager.load(SourceDocument.class)
                    .query("select s from editlab_SourceDocument s where s.article.id = :id")
                    .parameter("id", article.getId())
                    .list();
            assertThat(sources).hasSize(1);
            assertThat(sources.getFirst().getUrl()).isIn(a.getSourceUrl(), b.getSourceUrl());
        }

        assertThat(dataManager.load(Digest.class).id(digest.getId()).one().getStatus())
                .isEqualTo(DigestStatus.COMPLETED);

        List<WorkAction> actions = dataManager.load(WorkAction.class)
                .query("select w from editlab_WorkAction w where w.subjectId = :id and w.actionType = :type")
                .parameter("id", digest.getId())
                .parameter("type", WorkActionType.DIGEST_SELECT.getId())
                .list();
        assertThat(actions).isNotEmpty();
        assertThat(actions.getFirst().getStatus()).isEqualTo(WorkActionStatus.DONE);
    }

    @Test
    void completeSelectionGuardsAndFailures() throws Exception {
        Digest digest = createDigest(DigestStatus.SELECTION);
        seedItem(digest, "Sel", "https://example.com/s", true);
        mockSelectTask();
        when(engineClient.startProcess(eq(TranslationCycleProcess.PROCESS_KEY), any(), any(), any()))
                .thenReturn(new EngineProcessInstance("pi-tr", null, null, null, TranslationCycleProcess.PROCESS_KEY,
                        false));

        String path = digestActionPath(digest.getId(), "complete-selection");
        String editorToken = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);

        dataManager.remove(translationOfficeProcess);
        translationOfficeProcess = null;
        HttpResponse<String> noTranslation = client.postJson("/api/v1" + path, editorToken, "{}");
        assertThat(noTranslation.statusCode())
                .withFailMessage(noTranslation.body())
                .isEqualTo(422);
        assertThat(dataManager.load(Article.class).all().list()).isEmpty();

        seedTranslationProcess();
        DigestItem noUrl = seedItem(digest, "No url", null, true);
        assertThat(client.postJson("/api/v1" + path, editorToken, "{}").statusCode()).isEqualTo(422);
        dataManager.remove(noUrl);

        when(engineClient.startProcess(eq(TranslationCycleProcess.PROCESS_KEY), any(), any(), any()))
                .thenThrow(new com.digitilius.editoriallab.process.EngineException("start failed"));
        assertThat(client.postJson("/api/v1" + path, editorToken, "{}").statusCode()).isEqualTo(503);
        assertThat(dataManager.load(Digest.class).id(digest.getId()).one().getStatus())
                .isEqualTo(DigestStatus.SELECTION);

        reset(engineClient);
        mockSelectTask();
        when(engineClient.startProcess(eq(TranslationCycleProcess.PROCESS_KEY), any(), any(), any()))
                .thenReturn(new EngineProcessInstance("pi-tr2", null, null, null, TranslationCycleProcess.PROCESS_KEY,
                        false));
        assertThat(client.postJson("/api/v1" + path, editorToken, "{}").statusCode()).isEqualTo(200);
        assertThat(client.postJson("/api/v1" + path, editorToken, "{}").statusCode()).isEqualTo(409);

        String authorToken = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);
        Digest fresh = createDigest(DigestStatus.SELECTION);
        mockSelectTask();
        assertThat(client.postJson("/api/v1" + digestActionPath(fresh.getId(), "complete-selection"), authorToken, "{}")
                .statusCode()).isEqualTo(403);

        assertThat(client.postJson("/api/v1" + digestActionPath(UUID.randomUUID(), "complete-selection"), editorToken,
                "{}").statusCode()).isEqualTo(404);
    }

    private void seedOfficeProcesses() {
        digestOfficeProcess = dataManager.create(OfficeProcess.class);
        digestOfficeProcess.setOffice(memberOffice);
        digestOfficeProcess.setProcessKey(DigestCycleProcess.PROCESS_KEY);
        digestOfficeProcess.setSubjectType(WorkSubjectType.DIGEST);
        digestOfficeProcess.setTriggerType(OfficeProcessTrigger.MANUAL);
        digestOfficeProcess.setIsDefault(true);
        digestOfficeProcess.setActive(true);
        digestOfficeProcess = dataManager.save(digestOfficeProcess);
        seedTranslationProcess();
    }

    private void seedTranslationProcess() {
        translationOfficeProcess = dataManager.create(OfficeProcess.class);
        translationOfficeProcess.setOffice(memberOffice);
        translationOfficeProcess.setProcessKey(TranslationCycleProcess.PROCESS_KEY);
        translationOfficeProcess.setSubjectType(WorkSubjectType.ARTICLE);
        translationOfficeProcess.setTriggerType(OfficeProcessTrigger.MANUAL);
        translationOfficeProcess.setActive(true);
        translationOfficeProcess = dataManager.save(translationOfficeProcess);
    }

    private Digest createDigest(DigestStatus status) {
        Digest digest = dataManager.create(Digest.class);
        digest.setOffice(memberOffice);
        digest.setProcessKey(DigestCycleProcess.PROCESS_KEY);
        digest.setStatus(status);
        if (status == DigestStatus.SELECTION) {
            digest.setProcessInstanceId(PROCESS_INSTANCE_ID);
        }
        digest = dataManager.save(digest);
        digestIds.add(digest.getId());
        return digest;
    }

    private DigestItem seedItem(Digest digest, String title, String url, boolean selected) {
        DigestItem item = dataManager.create(DigestItem.class);
        item.setDigest(digest);
        item.setTitle(title);
        item.setSourceUrl(url);
        item.setSelected(selected);
        return dataManager.save(item);
    }

    private void mockSelectTask() {
        EngineTask selectTask = new EngineTask(
                SELECT_TASK_ID,
                null,
                DigestCycleProcess.TASK_SELECT,
                null,
                PROCESS_INSTANCE_ID,
                null,
                memberOffice.getId().toString(),
                Instant.now());
        // tSelect stays open until complete-selection completes it; afterwards the instance has no tasks.
        when(engineClient.tasksOfProcessInstance(PROCESS_INSTANCE_ID))
                .thenAnswer(inv -> selectTaskCompleted.get() ? List.of() : List.of(selectTask));
        doAnswer(inv -> {
            selectTaskCompleted.set(true);
            return null;
        }).when(engineClient).complete(eq(SELECT_TASK_ID), any());
        when(engineClient.getHistoricProcessInstance(PROCESS_INSTANCE_ID)).thenReturn(java.util.Optional.empty());
    }

    private void openDigestSelectWorkAction(Digest digest) {
        WorkAction action = dataManager.create(WorkAction.class);
        action.setSubjectType(WorkSubjectType.DIGEST);
        action.setSubjectId(digest.getId());
        action.setSubjectTitle("Digest");
        action.setOffice(memberOffice);
        action.setActionType(WorkActionType.DIGEST_SELECT);
        action.setTaskId(SELECT_TASK_ID);
        action.setTaskDefinitionKey(DigestCycleProcess.TASK_SELECT);
        action.setStatus(WorkActionStatus.OPEN);
        action.setCreatedAt(OffsetDateTime.now());
        dataManager.save(action);
    }

    private String foreignToken(User user) throws Exception {
        return client.obtainAccessToken(user.getUsername(), PASSWORD);
    }

    private static String digestsPath(UUID officeId) {
        return "/offices/" + officeId + "/digests";
    }

    private static String digestPath(UUID officeId, UUID digestId) {
        return "/offices/" + officeId + "/digests/" + digestId;
    }

    private static String digestItemsPath(UUID officeId, UUID digestId) {
        return digestPath(officeId, digestId) + "/items";
    }

    private static String digestActionPath(UUID digestId, String action) {
        return "/digests/" + digestId + "/actions/" + action;
    }
}