// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.Event;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.entity.WorkAction;
import com.digitilius.editoriallab.entity.WorkActionStatus;
import com.digitilius.editoriallab.entity.WorkActionType;
import com.digitilius.editoriallab.entity.BasicEntity;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.security.OwnArticlesRole;
import com.digitilius.editoriallab.service.AgentIdentityService;
import com.digitilius.editoriallab.service.ArticleService;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;

/**
 * Deployment, process start and task operations of the core against the real engine with article-cycle
 * BPMN v3. Skipped when Docker is not available.
 */
@SpringBootTest
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
@Testcontainers(disabledWithoutDocker = true)
class ArticleCycleEngineIntegrationTest {

    @DynamicPropertySource
    static void engineProperties(DynamicPropertyRegistry registry) {
        EngineContainers.register(registry);
    }

    @Autowired
    DataManager dataManager;

    @Autowired
    SystemAuthenticator systemAuthenticator;

    @Autowired
    ArticleService articleService;

    @Autowired
    ArticleProcessStarter articleProcessStarter;

    @Autowired
    ProcessDeployer processDeployer;

    @Autowired
    TaskProjection taskProjection;

    @Autowired
    AgentIdentityService agentIdentityService;

    @Autowired
    ArticleActionService articleActionService;

    @Autowired
    WriterTaskService writerTaskService;

    @MockitoSpyBean
    EngineClient engineClient;

    final List<Object> toRemove = new ArrayList<>();

    EditorialOffice office;
    User author;
    Membership authorMembership;

    @BeforeEach
    void setUp() {
        office = dataManager.create(EditorialOffice.class);
        office.setName("Engine office");
        office.setSlug("engine-office-" + System.nanoTime());
        office = dataManager.save(office);
        toRemove.add(office);

        author = dataManager.create(User.class);
        author.setUsername("engine-author-" + System.nanoTime());
        author = dataManager.save(author);
        toRemove.add(author);

        authorMembership = dataManager.create(Membership.class);
        authorMembership.setUser(author);
        authorMembership.setOffice(office);
        authorMembership.setRole(MembershipRole.AUTHOR);
        authorMembership.setActive(true);
        authorMembership = dataManager.save(authorMembership);
        toRemove.add(authorMembership);

        assignRole(MemberRole.CODE, RoleAssignmentRoleType.RESOURCE);
        assignRole(IsolationRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
        assignRole(OwnArticlesRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
    }

    @AfterEach
    void tearDown() {
        Mockito.reset(engineClient);
        TestEventCleanup.prepareOfficeTeardownFromObjects(dataManager, toRemove);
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

    @Test
    void articleCreationStartsProcessWithDraftTaskForAuthor() {
        Article article = createArticle("Process start");

        String processInstanceId = reload(article).getProcessInstanceId();
        assertThat(processInstanceId).isNotNull();

        List<EngineProcessInstance> running = engineClient.findProcessInstances(tenant(), article.getId().toString());
        assertThat(running).extracting(EngineProcessInstance::id).containsExactly(processInstanceId);

        List<EngineTask> tasks = engineClient.tasksOfProcessInstance(processInstanceId);
        assertThat(tasks).hasSize(1);
        assertThat(tasks.getFirst().taskDefinitionKey()).isEqualTo(ArticleCycleProcess.TASK_DRAFT);
        assertThat(tasks.getFirst().assignee()).isEqualTo(authorMembership.getId().toString());
        assertThat(tasks.getFirst().tenantId()).isEqualTo(tenant());
    }

    @Test
    void writerArticleStartsAtWriterTaskWithAgentAssignee() {
        Membership agentMembership = agentIdentityService.ensureAgent(office.getId());
        Article article = createWriterArticle("Writer start");

        String processInstanceId = reload(article).getProcessInstanceId();
        assertThat(processInstanceId).isNotNull();

        List<EngineTask> tasks = engineClient.tasksOfProcessInstance(processInstanceId);
        assertThat(tasks).hasSize(1);
        assertThat(tasks.getFirst().taskDefinitionKey()).isEqualTo(ArticleCycleProcess.TASK_WRITER);
        assertThat(tasks.getFirst().assignee()).isEqualTo(agentMembership.getId().toString());

        Article projected = reloadWithAssignee(article);
        assertThat(projected.getState()).isEqualTo(ArticleState.ASSIGNMENT);
        assertThat(projected.getCurrentAssignee().getId()).isEqualTo(agentMembership.getId());

        List<WorkAction> open = systemAuthenticator.withSystem(() -> dataManager.load(WorkAction.class)
                .query("select e from editlab_WorkAction e where e.subjectType = 'ARTICLE' and e.subjectId = :id "
                        + "and e.status = :open")
                .parameter("id", article.getId())
                .parameter("open", WorkActionStatus.OPEN.getId())
                .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE).add("membership", FetchPlan.BASE))
                .list());
        assertThat(open).hasSize(1);
        assertThat(open.getFirst().getActionType()).isEqualTo(WorkActionType.WRITE);
        assertThat(open.getFirst().getMembership().getId()).isEqualTo(agentMembership.getId());
    }

    @Test
    void takeOverCompletesWriterAndProjectsDraftForAuthor() {
        agentIdentityService.ensureAgent(office.getId());
        Article article = createWriterArticle("Take over");

        taskProjection.reconcileArticle(article.getId());

        articleActionService.perform(
                article.getId(), author.getId(), ArticleActionService.TAKE_OVER, null, null, false);

        String processInstanceId = reload(article).getProcessInstanceId();
        List<EngineTask> tasks = engineClient.tasksOfProcessInstance(processInstanceId);
        assertThat(tasks).hasSize(1);
        assertThat(tasks.getFirst().taskDefinitionKey()).isEqualTo(ArticleCycleProcess.TASK_DRAFT);
        assertThat(tasks.getFirst().assignee()).isEqualTo(authorMembership.getId().toString());

        Article projected = reloadWithAssignee(article);
        assertThat(projected.getState()).isEqualTo(ArticleState.DRAFT);
        assertThat(projected.getCurrentAssignee().getId()).isEqualTo(authorMembership.getId());

        List<WorkAction> open = systemAuthenticator.withSystem(() -> dataManager.load(WorkAction.class)
                .query("select e from editlab_WorkAction e where e.subjectType = 'ARTICLE' and e.subjectId = :id "
                        + "and e.status = :open")
                .parameter("id", article.getId())
                .parameter("open", WorkActionStatus.OPEN.getId())
                .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE).add("membership", FetchPlan.BASE))
                .list());
        assertThat(open).hasSize(1);
        assertThat(open.getFirst().getActionType()).isEqualTo(WorkActionType.SELF_CHECK);
        assertThat(open.getFirst().getMembership().getId()).isEqualTo(authorMembership.getId());

        List<Event> takeOverEvents = systemAuthenticator.withSystem(() -> dataManager.load(Event.class)
                .query("select e from editlab_Event e where e.article.id = :id and e.type = :type")
                .parameter("id", article.getId())
                .parameter("type", EventType.STATE_CHANGED.getId())
                .list());
        assertThat(takeOverEvents.stream().map(Event::getPayload).filter(p -> p != null && p.contains("take-over")))
                .isNotEmpty();
    }

    @Test
    void completeWriterTaskWithoutAgentVersionNotAvailable() {
        agentIdentityService.ensureAgent(office.getId());
        Article article = createWriterArticle("Agent path blocked");

        taskProjection.reconcileArticle(article.getId());

        assertThatThrownBy(() -> writerTaskService.completeWriterTask(article.getId()))
                .isInstanceOfSatisfying(
                        ProcessActionException.class,
                        e -> assertThat(e.getReason()).isEqualTo(ProcessActionException.Reason.NOT_AVAILABLE));
    }

    @Test
    void deploymentIsIdempotentPerOffice() {
        processDeployer.forgetDeployments();
        processDeployer.ensureDeployed(office.getId());
        processDeployer.forgetDeployments();
        processDeployer.ensureDeployed(office.getId());
        processDeployer.deployAllOffices();

        assertThat(engineClient.findDeployments(tenant(), processDeployer.deploymentName())).hasSize(1);
    }

    @Test
    void repeatedStartReusesRunningInstance() {
        Article article = createArticle("Repeated start");
        String first = reload(article).getProcessInstanceId();

        Article stored = reload(article);
        stored.setProcessInstanceId(null);
        systemAuthenticator.runWithSystem(() -> dataManager.save(stored));

        assertThat(articleProcessStarter.start(article.getId())).isEqualTo(first);
        assertThat(reload(article).getProcessInstanceId()).isEqualTo(first);
        assertThat(engineClient.findProcessInstances(tenant(), article.getId().toString())).hasSize(1);
    }

    @Test
    void engineFailureDoesNotFailArticleCreation() {
        doThrow(new EngineUnavailableException("engine down", null))
                .when(engineClient).startProcess(anyString(), anyString(), anyString(), anyMap());

        Article article = createArticle("Engine down");

        assertThat(reload(article).getProcessInstanceId()).isNull();

        Mockito.reset(engineClient);
        assertThat(articleProcessStarter.tryStart(article.getId())).isPresent();
        assertThat(reload(article).getProcessInstanceId()).isNotNull();
    }

    @Test
    void reviewTaskCanBeClaimedOnceAndCompleted() {
        Article article = createArticle("Review");
        String processInstanceId = reload(article).getProcessInstanceId();
        EngineTask draft = engineClient.tasksOfProcessInstance(processInstanceId).getFirst();

        engineClient.complete(draft.id(), Map.of());
        runWave1(article);

        EngineTask review = engineClient.tasksOfProcessInstance(processInstanceId).stream()
                .filter(t -> ArticleCycleProcess.TASK_REVIEW.equals(t.taskDefinitionKey()))
                .findFirst()
                .orElseThrow();
        assertThat(review.assignee()).isNull();
        assertThat(engineClient.candidateGroups(review.id())).containsExactly(tenant() + ":editor");

        engineClient.claim(review.id(), "editor-one");
        engineClient.claim(review.id(), "editor-one");
        assertThatThrownBy(() -> engineClient.claim(review.id(), "editor-two"))
                .isInstanceOf(EngineConflictException.class);

        engineClient.complete(review.id(), Map.of(ArticleCycleProcess.VAR_REVIEW_DECISION, "closeMeaning"));
        runWave2(article);

        assertThat(engineClient.getTask(review.id())).isEmpty();
        assertThat(engineClient.getProcessInstance(processInstanceId)).isPresent();
        List<EngineTask> tasks = engineClient.tasksOfProcessInstance(processInstanceId);
        assertThat(tasks).singleElement()
                .satisfies(t -> assertThat(t.taskDefinitionKey()).isEqualTo(ArticleCycleProcess.TASK_VERIFY));
        EngineHistoricProcessInstance history = engineClient.getHistoricProcessInstance(processInstanceId).orElseThrow();
        assertThat(history.finished()).isFalse();
    }

    private void runWave1(Article article) {
        acquireAndCompleteEnqueue(article, ArticleCycleProcess.ELEMENT_ST_WAVE1);
        assertThat(engineClient.correlateMessage(
                tenant(),
                article.getId().toString(),
                ArticleCycleProcess.MESSAGE_RUNS_FINISHED,
                Map.of())).isEqualTo(MessageCorrelationResult.DELIVERED);
        taskProjection.reconcileArticle(article.getId());
    }

    private void runWave2(Article article) {
        acquireAndCompleteEnqueue(article, ArticleCycleProcess.ELEMENT_ST_WAVE2);
        taskProjection.reconcileArticle(article.getId());
    }

    private void acquireAndCompleteEnqueue(Article article, String elementId) {
        String processInstanceId = reload(article).getProcessInstanceId();
        EngineExternalJob job = pollEnqueueJob(processInstanceId, elementId);
        engineClient.complete(job.id(), "engine-test-worker", Map.of());
    }

    private EngineExternalJob pollEnqueueJob(String processInstanceId, String elementId) {
        for (int attempt = 0; attempt < 300; attempt++) {
            List<EngineExternalJob> jobs = engineClient.acquire(
                    ArticleCycleProcess.TOPIC_CHECKS_ENQUEUE,
                    java.time.Duration.ofSeconds(30),
                    20,
                    "engine-test-worker");
            EngineExternalJob match = null;
            // The whole batch is locked by this worker: give back every job that is not ours, also the ones
            // after the match.
            for (EngineExternalJob job : jobs) {
                if (match == null
                        && processInstanceId.equals(job.processInstanceId())
                        && elementId.equals(job.elementId())) {
                    match = job;
                    continue;
                }
                int retries = job.retries() == null ? 3 : job.retries();
                engineClient.fail(job.id(), "engine-test-worker", "foreign job for another test", retries,
                        java.time.Duration.ofSeconds(1));
            }
            if (match != null) {
                return match;
            }
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(e);
            }
        }
        throw new AssertionError("No job " + elementId + " for process " + processInstanceId);
    }

    private Article createArticle(String title) {
        Article article = systemAuthenticator.withUser(author.getUsername(), () -> articleService.create(
                office.getId(), title, ArticleSource.PASTE, null, null, null));
        toRemove.add(article);
        return article;
    }

    private Article createWriterArticle(String title) {
        Article article = systemAuthenticator.withUser(author.getUsername(), () -> articleService.create(
                office.getId(), title, ArticleSource.WRITER, null, null, null));
        toRemove.add(article);
        return article;
    }

    private Article reload(Article article) {
        return systemAuthenticator.withSystem(() -> dataManager.load(Article.class).id(article.getId()).one());
    }

    private Article reloadWithAssignee(Article article) {
        return systemAuthenticator.withSystem(() -> dataManager.load(Article.class)
                .id(article.getId())
                .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE).add("currentAssignee", FetchPlan.BASE))
                .one());
    }

    private String tenant() {
        return office.getId().toString();
    }

    private void assignRole(String roleCode, String roleType) {
        RoleAssignmentEntity assignment = dataManager.create(RoleAssignmentEntity.class);
        assignment.setUsername(author.getUsername());
        assignment.setRoleCode(roleCode);
        assignment.setRoleType(roleType);
        toRemove.add(dataManager.save(assignment));
    }

    private void remove(Object entity) {
        if (!(entity instanceof BasicEntity basic) || basic.getId() == null) {
            if (entity instanceof RoleAssignmentEntity assignment) {
                dataManager.remove(assignment);
            }
            return;
        }
        dataManager.load(entity.getClass()).id(basic.getId()).optional().ifPresent(loaded ->
                dataManager.save(new SaveContext()
                        .removing(loaded)
                        .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
    }
}