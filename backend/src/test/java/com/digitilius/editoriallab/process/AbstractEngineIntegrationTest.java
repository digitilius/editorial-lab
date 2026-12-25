// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.BasicEntity;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EngineWebhookEvent;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.WorkAction;
import com.digitilius.editoriallab.process.webhook.WebhookSignatureVerifier;
import com.digitilius.editoriallab.security.EditorRole;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.security.OwnArticlesRole;
import com.digitilius.editoriallab.service.ArticleService;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.Await;
import com.digitilius.editoriallab.test_support.EngineContainers;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.SaveContext;
import io.jmix.core.security.SystemAuthenticator;
import io.jmix.data.PersistenceHints;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Shared setup of the web-level engine tests: the real engine image, an office with an author and an
 * editor, and helpers for articles, work actions and signed webhooks. Skipped without Docker.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
@Testcontainers(disabledWithoutDocker = true)
abstract class AbstractEngineIntegrationTest {

    static final String PASSWORD = "secret";
    static final String INTEGRATION_WORKER_ID = "editorial-integration-test";
    static final Duration EXTERNAL_JOB_LOCK = Duration.ofSeconds(30);
    private static final Duration JOB_ACQUIRE_TIMEOUT = Duration.ofSeconds(60);
    private static final Duration JOB_ACQUIRE_POLL = Duration.ofMillis(200);

    @DynamicPropertySource
    static void engineProperties(DynamicPropertyRegistry registry) {
        EngineContainers.register(registry);
    }

    @Value("${local.server.port}")
    int port;

    @Autowired
    DataManager dataManager;

    @Autowired
    SystemAuthenticator systemAuthenticator;

    @Autowired
    ArticleService articleService;

    @Autowired
    EngineClient engineClient;

    @Autowired
    TaskProjection taskProjection;

    final HttpClient http = HttpClient.newHttpClient();
    final List<Object> toRemove = new ArrayList<>();

    EditorialOffice office;
    User author;
    User editor;
    User secondEditor;
    Membership authorMembership;
    Membership editorMembership;
    Membership secondEditorMembership;

    @BeforeEach
    void setUpOffice() {
        office = dataManager.create(EditorialOffice.class);
        office.setName("Engine office");
        office.setSlug("engine-office-" + System.nanoTime());
        office = dataManager.save(office);
        toRemove.add(office);

        author = saveUser("engine-author");
        editor = saveUser("engine-editor");
        secondEditor = saveUser("engine-editor-two");
        authorMembership = saveMembership(author, MembershipRole.AUTHOR);
        editorMembership = saveMembership(editor, MembershipRole.EDITOR);
        secondEditorMembership = saveMembership(secondEditor, MembershipRole.EDITOR);
        grantMemberRoles(author);
        grantMemberRoles(editor);
        assignRole(editor, EditorRole.CODE, RoleAssignmentRoleType.RESOURCE);
        grantMemberRoles(secondEditor);
        assignRole(secondEditor, EditorRole.CODE, RoleAssignmentRoleType.RESOURCE);
    }

    @AfterEach
    void tearDownOffice() {
        List<EngineWebhookEvent> events = dataManager.load(EngineWebhookEvent.class)
                .query("select e from editlab_EngineWebhookEvent e where e.tenantId = :tenant")
                .parameter("tenant", tenant())
                .list();
        events.forEach(dataManager::remove);
        TestEventCleanup.prepareOfficeTeardownFromObjects(dataManager, toRemove);
        for (Object entity : toRemove) {
            if (entity instanceof Article article) {
                removeVersions(article);
            }
        }
        List<Object> offices = new ArrayList<>();
        for (int i = toRemove.size() - 1; i >= 0; i--) {
            Object entity = toRemove.get(i);
            if (entity instanceof EditorialOffice) {
                offices.add(entity);
                continue;
            }
            remove(entity);
        }
        TestEventCleanup.deleteLeftoverOfficeMemberships(dataManager, toRemove);
        offices.forEach(this::remove);
    }

    private void removeVersions(Article article) {
        dataManager.load(Article.class).id(article.getId()).optional().ifPresent(loaded -> {
            if (loaded.getCurrentVersion() != null) {
                loaded.setCurrentVersion(null);
                dataManager.save(new SaveContext().saving(loaded).setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
            }
        });
        List<TextVersion> versions = dataManager.load(TextVersion.class)
                .query("select v from editlab_TextVersion v where v.article.id = :id")
                .parameter("id", article.getId())
                .list();
        if (!versions.isEmpty()) {
            dataManager.save(new SaveContext().removing(versions).setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
        }
    }

    Article createArticle(String title) {
        Article article = systemAuthenticator.withUser(author.getUsername(), () -> articleService.create(
                office.getId(), title, ArticleSource.PASTE, null, null, null));
        toRemove.add(article);
        return article;
    }

    Article createWriterArticle(String title) {
        Article article = systemAuthenticator.withUser(author.getUsername(), () -> articleService.create(
                office.getId(), title, ArticleSource.WRITER, null, null, null));
        toRemove.add(article);
        return article;
    }

    Article reload(Article article) {
        return systemAuthenticator.withSystem(() -> dataManager.load(Article.class)
                .id(article.getId())
                .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE).add("currentAssignee", FetchPlan.BASE))
                .one());
    }

    List<WorkAction> actions(Article article) {
        return systemAuthenticator.withSystem(() -> dataManager.load(WorkAction.class)
                .query("select e from editlab_WorkAction e where e.subjectType = 'ARTICLE' and e.subjectId = :id "
                        + "order by e.createdAt, e.taskDefinitionKey")
                .parameter("id", article.getId())
                .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE).add("membership", FetchPlan.BASE))
                .list());
    }

    EngineTask activeTask(Article article) {
        return requireActiveUserTask(article, null);
    }

    EngineExternalJob acquireExternalJob(String topic, Article article, String elementId) {
        String processInstanceId = reload(article).getProcessInstanceId();
        EngineExternalJob[] found = new EngineExternalJob[1];
        Await.until(() -> {
                    List<EngineExternalJob> jobs = engineClient.acquire(
                            topic, EXTERNAL_JOB_LOCK, 20, INTEGRATION_WORKER_ID);
                    if (jobs.isEmpty()) {
                        return false;
                    }
                    // The whole batch is locked by this worker: release every job that is not ours, also the ones
                    // after the match, or another test would wait for their lock to expire.
                    for (EngineExternalJob job : jobs) {
                        if (found[0] == null
                                && processInstanceId.equals(job.processInstanceId())
                                && elementId.equals(job.elementId())) {
                            found[0] = job;
                        } else {
                            releaseForeignJob(job);
                        }
                    }
                    return found[0] != null;
                },
                JOB_ACQUIRE_TIMEOUT,
                JOB_ACQUIRE_POLL,
                "No external job for process " + processInstanceId + " topic " + topic + " element " + elementId);
        return found[0];
    }

    void releaseForeignJob(EngineExternalJob job) {
        int retries = job.retries() == null ? 3 : job.retries();
        // No retry timeout: a timeout keeps the lock set until the engine's expired-job reset runs (about a minute),
        // while a plain fail with unchanged retries makes the job acquirable again at once.
        engineClient.fail(job.id(), INTEGRATION_WORKER_ID, "foreign job for another test", retries, null);
    }

    void completeExternalJob(EngineExternalJob job) {
        engineClient.complete(job.id(), INTEGRATION_WORKER_ID, Map.of());
    }

    /** Completes wave-1 jobs and correlates {@code runsFinished}; does not reconcile. */
    protected void completeWave1ExternalSteps(Article article) {
        completeExternalJob(acquireExternalJob(
                ArticleCycleProcess.TOPIC_CHECKS_ENQUEUE, article, ArticleCycleProcess.ELEMENT_ST_WAVE1));
        assertThat(engineClient.correlateMessage(
                tenant(),
                article.getId().toString(),
                ArticleCycleProcess.MESSAGE_RUNS_FINISHED,
                Map.of())).isEqualTo(MessageCorrelationResult.DELIVERED);
    }

    void completeWave1(Article article) {
        completeWave1ExternalSteps(article);
        taskProjection.reconcileArticle(article.getId());
    }

    protected void completeWave2ExternalSteps(Article article) {
        completeExternalJob(acquireExternalJob(
                ArticleCycleProcess.TOPIC_CHECKS_ENQUEUE, article, ArticleCycleProcess.ELEMENT_ST_WAVE2));
    }

    void completeWave2(Article article) {
        completeWave2ExternalSteps(article);
        taskProjection.reconcileArticle(article.getId());
    }

    void completeWave1ViaExpire(Article article) {
        completeExternalJob(acquireExternalJob(
                ArticleCycleProcess.TOPIC_CHECKS_ENQUEUE, article, ArticleCycleProcess.ELEMENT_ST_WAVE1));
        EngineExternalJob[] expireJob = new EngineExternalJob[1];
        Await.until(() -> {
                    List<EngineExternalJob> jobs = engineClient.acquire(
                            ArticleCycleProcess.TOPIC_CHECKS_EXPIRE, EXTERNAL_JOB_LOCK, 20, INTEGRATION_WORKER_ID);
                    if (jobs.isEmpty()) {
                        return false;
                    }
                    String processInstanceId = reload(article).getProcessInstanceId();
                    for (EngineExternalJob job : jobs) {
                        if (expireJob[0] == null
                                && processInstanceId.equals(job.processInstanceId())
                                && ArticleCycleProcess.ELEMENT_ST_EXPIRE1.equals(job.elementId())) {
                            expireJob[0] = job;
                        } else {
                            releaseForeignJob(job);
                        }
                    }
                    return expireJob[0] != null;
                },
                JOB_ACQUIRE_TIMEOUT,
                JOB_ACQUIRE_POLL,
                "No stExpire1 job for article " + article.getId());
        completeExternalJob(expireJob[0]);
        taskProjection.reconcileArticle(article.getId());
    }

    Optional<EngineTask> findActiveUserTask(Article article, @org.springframework.lang.Nullable String taskDefinitionKey) {
        return engineClient.tasksOfProcessInstance(reload(article).getProcessInstanceId()).stream()
                .filter(t -> ArticleCycleProcess.actionTypeOf(t.taskDefinitionKey()).isPresent())
                .filter(t -> taskDefinitionKey == null || taskDefinitionKey.equals(t.taskDefinitionKey()))
                .findFirst();
    }

    EngineTask requireActiveUserTask(Article article, @org.springframework.lang.Nullable String taskDefinitionKey) {
        return findActiveUserTask(article, taskDefinitionKey).orElseThrow(() -> new AssertionError(
                "No active user task"
                        + (taskDefinitionKey == null ? "" : " " + taskDefinitionKey)
                        + " on article "
                        + article.getId()));
    }

    String tenant() {
        return office.getId().toString();
    }

    /** A webhook body as the engine sends it for a task of the article. */
    String webhookBody(String eventId, String eventType, Article article, String taskId) {
        return """
                {"eventId":"%s","eventType":"%s","taskId":"%s","processInstanceId":"%s",
                "processDefinitionKey":"mvpArticleCycle","businessKey":"%s","tenantId":"%s"}
                """.formatted(eventId, eventType, taskId, reload(article).getProcessInstanceId(),
                article.getId(), tenant());
    }

    HttpResponse<String> postWebhook(String body, String signature, String eventId) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/engine/webhooks"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        if (signature != null) {
            request.header("X-Webhook-Signature", signature);
        }
        if (eventId != null) {
            request.header("X-Webhook-Event-Id", eventId);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    HttpResponse<String> postSignedWebhook(String body, String eventId) throws Exception {
        return postWebhook(body, WebhookSignatureVerifier.sign(EngineContainers.WEBHOOK_SECRET,
                body.getBytes(StandardCharsets.UTF_8)), eventId);
    }

    static String newEventId() {
        return UUID.randomUUID().toString();
    }

    private User saveUser(String prefix) {
        User user = dataManager.create(User.class);
        user.setUsername(prefix + "-" + System.nanoTime());
        user.setPassword("{noop}" + PASSWORD);
        User saved = dataManager.save(user);
        toRemove.add(saved);
        return saved;
    }

    private Membership saveMembership(User user, MembershipRole role) {
        Membership membership = dataManager.create(Membership.class);
        membership.setUser(user);
        membership.setOffice(office);
        membership.setRole(role);
        membership.setActive(true);
        Membership saved = dataManager.save(membership);
        toRemove.add(saved);
        return saved;
    }

    private void grantMemberRoles(User user) {
        assignRole(user, MemberRole.CODE, RoleAssignmentRoleType.RESOURCE);
        assignRole(user, IsolationRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
        assignRole(user, OwnArticlesRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
    }

    void assignRole(User user, String roleCode, String roleType) {
        RoleAssignmentEntity assignment = dataManager.create(RoleAssignmentEntity.class);
        assignment.setUsername(user.getUsername());
        assignment.setRoleCode(roleCode);
        assignment.setRoleType(roleType);
        toRemove.add(dataManager.save(assignment));
    }

    private void remove(Object entity) {
        if (entity instanceof RoleAssignmentEntity assignment) {
            dataManager.load(RoleAssignmentEntity.class).id(assignment.getId()).optional().ifPresent(dataManager::remove);
            return;
        }
        if (!(entity instanceof BasicEntity basic) || basic.getId() == null) {
            return;
        }
        dataManager.load(entity.getClass()).id(basic.getId()).optional().ifPresent(loaded ->
                dataManager.save(new SaveContext()
                        .removing(loaded)
                        .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
    }
}
