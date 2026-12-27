// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Event;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.WorkAction;
import com.digitilius.editoriallab.entity.WorkActionStatus;
import com.digitilius.editoriallab.entity.WorkActionType;
import com.digitilius.editoriallab.entity.WorkSubjectType;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.security.UserRepository;
import io.jmix.data.PersistenceHints;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@SpringBootTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class TaskProjectionTest {

    private static final String PROCESS_INSTANCE_ID = "pi-task-projection-test";

    @Autowired
    TaskProjection taskProjection;

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    @MockitoBean
    EngineClient engineClient;

    EditorialOffice office;
    Article article;
    WorkSubjectRef subjectRef;

    @BeforeEach
    void setUp() {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = dataManager.create(EditorialOffice.class);
        office.setName("Task projection office");
        office.setSlug("task-projection-" + System.nanoTime());
        office = dataManager.save(office);

        Membership editor = dataManager.create(Membership.class);
        editor.setUser(admin);
        editor.setOffice(office);
        editor.setRole(MembershipRole.EDITOR);
        editor.setActive(true);
        editor = dataManager.save(editor);

        article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Task projection article");
        article.setAuthor(editor);
        article.setState(ArticleState.READY_TO_RELEASE);
        article.setProcessInstanceId(PROCESS_INSTANCE_ID);
        article = dataManager.save(article);

        subjectRef = new WorkSubjectRef(
                WorkSubjectType.ARTICLE,
                article.getId(),
                office.getId(),
                article.getId().toString(),
                TranslationCycleProcess.PROCESS_KEY);
    }

    @AfterEach
    void tearDown() {
        if (office != null) {
            TestEventCleanup.deleteForOffices(dataManager, List.of(office));
            UUID officeId = office.getId();
            removeAll(WorkAction.class, "editlab_WorkAction", officeId);
            removeAll(Article.class, "editlab_Article", officeId);
            removeAll(Membership.class, "editlab_Membership", officeId);
            removeEntity(office);
            office = null;
        }
    }

    @Test
    void translationCycleWaitingOnPublishKeepsReadyToRelease() {
        when(engineClient.tasksOfProcessInstance(eq(PROCESS_INSTANCE_ID))).thenReturn(List.of());
        when(engineClient.getHistoricProcessInstance(PROCESS_INSTANCE_ID)).thenReturn(Optional.empty());

        Optional<ArticleState> state = taskProjection.reconcileProcessInstance(PROCESS_INSTANCE_ID, subjectRef);

        assertThat(state).contains(ArticleState.READY_TO_RELEASE);
        Article reloaded = dataManager.load(Article.class).id(article.getId()).one();
        assertThat(reloaded.getState()).isEqualTo(ArticleState.READY_TO_RELEASE);

        List<Event> stateChanges = dataManager.load(Event.class)
                .query("select e from editlab_Event e where e.article.id = :id and e.type = :type")
                .parameter("id", article.getId())
                .parameter("type", EventType.STATE_CHANGED.getId())
                .list();
        assertThat(stateChanges).noneMatch(e -> e.getPayload() != null
                && e.getPayload().contains("\"from\":" + ArticleState.READY_TO_RELEASE.getId())
                && e.getPayload().contains("\"to\":" + ArticleState.DRAFT.getId()));
    }

    @Test
    void translationCycleFinishedAtEndPublishedBecomesPublished() {
        when(engineClient.tasksOfProcessInstance(eq(PROCESS_INSTANCE_ID))).thenReturn(List.of());
        when(engineClient.getHistoricProcessInstance(PROCESS_INSTANCE_ID)).thenReturn(Optional.of(
                new EngineHistoricProcessInstance(
                        PROCESS_INSTANCE_ID,
                        article.getId().toString(),
                        office.getId().toString(),
                        TranslationCycleProcess.PROCESS_KEY,
                        "translationCycle:1:abc",
                        Instant.parse("2026-01-01T12:00:00Z"),
                        TranslationCycleProcess.END_PUBLISHED,
                        null)));

        Optional<ArticleState> state = taskProjection.reconcileProcessInstance(PROCESS_INSTANCE_ID, subjectRef);

        assertThat(state).contains(ArticleState.PUBLISHED);
        assertThat(dataManager.load(Article.class).id(article.getId()).one().getState())
                .isEqualTo(ArticleState.PUBLISHED);
    }

    @Test
    void reconcileClosesOpenWorkActionWhenTaskNoLongerActive() {
        WorkAction open = dataManager.create(WorkAction.class);
        open.setSubjectType(WorkSubjectType.ARTICLE);
        open.setSubjectId(article.getId());
        open.setSubjectTitle(article.getTitle());
        open.setOffice(office);
        open.setActionType(WorkActionType.RELEASE);
        open.setTaskId("release-task-idle-close");
        open.setTaskDefinitionKey(TranslationCycleProcess.TASK_RELEASE);
        open.setStatus(WorkActionStatus.OPEN);
        open.setCreatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        open = dataManager.save(open);

        when(engineClient.tasksOfProcessInstance(eq(PROCESS_INSTANCE_ID))).thenReturn(List.of());
        when(engineClient.getHistoricProcessInstance(PROCESS_INSTANCE_ID)).thenReturn(Optional.empty());

        taskProjection.reconcileProcessInstance(PROCESS_INSTANCE_ID, subjectRef);

        WorkAction reloaded = dataManager.load(WorkAction.class).id(open.getId()).one();
        assertThat(reloaded.getStatus()).isEqualTo(WorkActionStatus.DONE);
        assertThat(reloaded.getClosedAt()).isNotNull();
    }

    @Test
    void secondReconcileIsNoOpWhenWorkActionAlreadyClosed() {
        WorkAction closed = dataManager.create(WorkAction.class);
        closed.setSubjectType(WorkSubjectType.ARTICLE);
        closed.setSubjectId(article.getId());
        closed.setSubjectTitle(article.getTitle());
        closed.setOffice(office);
        closed.setActionType(WorkActionType.RELEASE);
        closed.setTaskId("release-task-already-done");
        closed.setTaskDefinitionKey(TranslationCycleProcess.TASK_RELEASE);
        closed.setStatus(WorkActionStatus.DONE);
        closed.setCreatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        closed.setClosedAt(OffsetDateTime.now(ZoneOffset.UTC));
        closed = dataManager.save(closed);

        when(engineClient.tasksOfProcessInstance(eq(PROCESS_INSTANCE_ID))).thenReturn(List.of());
        when(engineClient.getHistoricProcessInstance(PROCESS_INSTANCE_ID)).thenReturn(Optional.empty());

        Optional<ArticleState> first = taskProjection.reconcileProcessInstance(PROCESS_INSTANCE_ID, subjectRef);
        Optional<ArticleState> second = taskProjection.reconcileProcessInstance(PROCESS_INSTANCE_ID, subjectRef);

        assertThat(first).contains(ArticleState.READY_TO_RELEASE);
        assertThat(second).contains(ArticleState.READY_TO_RELEASE);
        WorkAction reloaded = dataManager.load(WorkAction.class).id(closed.getId()).one();
        assertThat(reloaded.getStatus()).isEqualTo(WorkActionStatus.DONE);
        assertThat(reloaded.getClosedAt()).isEqualTo(closed.getClosedAt());
    }

    @Test
    void concurrentReconcileDoesNotSurfaceOptimisticLockFailure() throws Exception {
        WorkAction open = dataManager.create(WorkAction.class);
        open.setSubjectType(WorkSubjectType.ARTICLE);
        open.setSubjectId(article.getId());
        open.setSubjectTitle(article.getTitle());
        open.setOffice(office);
        open.setActionType(WorkActionType.RELEASE);
        open.setTaskId("release-task-concurrent");
        open.setTaskDefinitionKey(TranslationCycleProcess.TASK_RELEASE);
        open.setStatus(WorkActionStatus.OPEN);
        open.setCreatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        dataManager.save(open);

        when(engineClient.tasksOfProcessInstance(eq(PROCESS_INSTANCE_ID))).thenReturn(List.of());
        when(engineClient.getHistoricProcessInstance(PROCESS_INSTANCE_ID)).thenReturn(Optional.empty());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Optional<ArticleState>> first = pool.submit(() -> {
                ready.countDown();
                start.await(10, TimeUnit.SECONDS);
                return taskProjection.reconcileProcessInstance(PROCESS_INSTANCE_ID, subjectRef);
            });
            Future<Optional<ArticleState>> second = pool.submit(() -> {
                ready.countDown();
                start.await(10, TimeUnit.SECONDS);
                return taskProjection.reconcileProcessInstance(PROCESS_INSTANCE_ID, subjectRef);
            });
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            first.get(30, TimeUnit.SECONDS);
            second.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        List<WorkAction> actions = dataManager.load(WorkAction.class)
                .query("select e from editlab_WorkAction e where e.taskId = :taskId")
                .parameter("taskId", "release-task-concurrent")
                .list();
        assertThat(actions).hasSize(1);
        assertThat(actions.getFirst().getStatus()).isEqualTo(WorkActionStatus.DONE);
    }

    private void removeEntity(Object entity) {
        dataManager.save(new SaveContext()
                .removing(entity)
                .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
    }

    private <T> void removeAll(Class<T> type, String entityName, UUID officeId) {
        dataManager.load(type)
                .query("select e from " + entityName + " e where e.office.id = :officeId")
                .parameter("officeId", officeId)
                .list()
                .forEach(this::removeEntity);
    }
}