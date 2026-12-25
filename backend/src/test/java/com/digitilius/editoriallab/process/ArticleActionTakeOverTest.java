// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Event;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.WorkAction;
import com.digitilius.editoriallab.entity.WorkActionStatus;
import com.digitilius.editoriallab.entity.WorkActionType;
import com.digitilius.editoriallab.security.EditorRole;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.security.OwnArticlesRole;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.TimeSource;
import io.jmix.core.security.UserRepository;
import io.jmix.data.PersistenceHints;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.lang.Nullable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ArticleActionTakeOverTest {

    private static final String PROCESS_INSTANCE_ID = "pi-take-over";
    private static final String WRITER_TASK_ID = "writer-task-take-over";
    private static final String DRAFT_TASK_ID = "draft-task-take-over";
    @Autowired
    ArticleActionService articleActionService;

    @Autowired
    DataManager dataManager;

    @Autowired
    TimeSource timeSource;

    @Autowired
    UserRepository userRepository;

    @MockitoBean
    EngineClient engineClient;

    EditorialOffice office;
    Article article;
    WorkAction openAction;
    Membership editorMembership;
    Membership authorMembership;
    User editorUser;
    User authorUser;

    @BeforeEach
    void seedUsersAndOffice() {
        office = dataManager.create(EditorialOffice.class);
        office.setName("Take-over office");
        office.setSlug("take-over-" + System.nanoTime());
        office = dataManager.save(office);

        authorUser = createUser("take-over-author");
        editorUser = createUser("take-over-editor");
        authorMembership = saveMembership(authorUser, MembershipRole.AUTHOR);
        editorMembership = saveMembership(editorUser, MembershipRole.EDITOR);
        grantApiRoles(authorUser);
        grantApiRoles(editorUser);
        assignRole(editorUser, EditorRole.CODE);
    }

    @AfterEach
    void cleanup() {
        TestEventCleanup.deleteForOffices(dataManager, List.of(office));
        UUID officeId = office.getId();
        removeAll(WorkAction.class, "editlab_WorkAction", officeId);
        dataManager.load(Article.class)
                .query("select e from editlab_Article e where e.office.id = :o")
                .parameter("o", officeId)
                .list()
                .forEach(loaded -> {
                    loaded.setCurrentVersion(null);
                    dataManager.save(loaded);
                });
        removeAll(TextVersion.class, "editlab_TextVersion", officeId);
        removeAll(Article.class, "editlab_Article", officeId);
        for (User user : List.of(authorUser, editorUser)) {
            dataManager.load(RoleAssignmentEntity.class)
                    .query("select e from sec_RoleAssignmentEntity e where e.username = :u")
                    .parameter("u", user.getUsername())
                    .list()
                    .forEach(this::removeEntity);
        }
        removeAll(Membership.class, "editlab_Membership", officeId);
        removeEntity(authorUser);
        removeEntity(editorUser);
        removeEntity(office);
    }

    @Test
    void panelShowsTakeOverForAuthorOnly() {
        seedAssignmentArticle();
        ArticleActionService.Panel authorPanel =
                articleActionService.panel(article.getId(), authorUser.getId());
        assertThat(authorPanel.buttons()).hasSize(1).first().satisfies(button -> {
            assertThat(button.action()).isEqualTo(ArticleActionService.TAKE_OVER);
            assertThat(button.label()).isEqualTo("Напишу сам");
            assertThat(button.enabled()).isTrue();
        });

        ArticleActionService.Panel editorPanel =
                articleActionService.panel(article.getId(), editorUser.getId());
        assertThat(editorPanel.buttons()).isEmpty();
    }

    @Test
    void performTakeOver_authorCompletesWriterAndRecordsEvent() {
        seedAssignmentArticle();
        stubWriterThenDraftTasks();

        articleActionService.perform(
                article.getId(), authorUser.getId(), ArticleActionService.TAKE_OVER, null, null, false);

        verify(engineClient).complete(WRITER_TASK_ID, Map.of());
        verify(engineClient, never()).claim(anyString(), anyString());

        Event stateChanged = findTakeOverStateChangeEvent().orElseThrow();
        assertThat(stateChanged.getPayload()).contains("\"action\":\"take-over\"");
        assertThat(stateChanged.getPayload()).contains("\"from\":10");
        assertThat(stateChanged.getPayload()).contains("\"to\":20");
    }

    @Test
    void performTakeOver_editorForbidden() {
        seedAssignmentArticle();

        assertThatThrownBy(() -> articleActionService.perform(
                        article.getId(),
                        editorUser.getId(),
                        ArticleActionService.TAKE_OVER,
                        null,
                        null,
                        false))
                .isInstanceOf(AccessDeniedException.class);
        verify(engineClient, never()).complete(anyString(), any());
    }

    @Test
    void performTakeOver_notAvailableOnDraft() {
        seedDraftArticle();

        assertThatThrownBy(() -> articleActionService.perform(
                        article.getId(),
                        authorUser.getId(),
                        ArticleActionService.TAKE_OVER,
                        null,
                        null,
                        false))
                .isInstanceOfSatisfying(
                        ProcessActionException.class,
                        e -> assertThat(e.getReason()).isEqualTo(ProcessActionException.Reason.NOT_AVAILABLE));
    }

    @Test
    void performTakeOver_staleTaskNotAvailable() {
        seedAssignmentArticle();
        when(engineClient.getTask(WRITER_TASK_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> articleActionService.perform(
                        article.getId(),
                        authorUser.getId(),
                        ArticleActionService.TAKE_OVER,
                        null,
                        null,
                        false))
                .isInstanceOfSatisfying(
                        ProcessActionException.class,
                        e -> assertThat(e.getReason()).isEqualTo(ProcessActionException.Reason.NOT_AVAILABLE));
    }

    private void seedAssignmentArticle() {
        article = createArticle(ArticleState.ASSIGNMENT);
        User agentUser = createUser("take-over-agent");
        Membership agentHolder = saveMembership(agentUser, MembershipRole.AUTHOR);

        openAction = createOpenAction(
                WorkActionType.WRITE, ArticleCycleProcess.TASK_WRITER, WRITER_TASK_ID, agentHolder);
        stubGetTask(WRITER_TASK_ID, ArticleCycleProcess.TASK_WRITER, agentHolder.getId().toString());
    }

    private void seedDraftArticle() {
        article = createArticle(ArticleState.DRAFT);
        openAction = createOpenAction(
                WorkActionType.SELF_CHECK, ArticleCycleProcess.TASK_DRAFT, DRAFT_TASK_ID, authorMembership);
        stubGetTask(DRAFT_TASK_ID, ArticleCycleProcess.TASK_DRAFT, authorMembership.getId().toString());
    }

    private void stubWriterThenDraftTasks() {
        EngineTask writer = new EngineTask(
                WRITER_TASK_ID,
                null,
                ArticleCycleProcess.TASK_WRITER,
                UUID.randomUUID().toString(),
                PROCESS_INSTANCE_ID,
                null,
                office.getId().toString(),
                null);
        EngineTask draft = new EngineTask(
                DRAFT_TASK_ID,
                null,
                ArticleCycleProcess.TASK_DRAFT,
                authorMembership.getId().toString(),
                PROCESS_INSTANCE_ID,
                null,
                office.getId().toString(),
                null);
        when(engineClient.tasksOfProcessInstance(PROCESS_INSTANCE_ID))
                .thenReturn(List.of(writer), List.of(draft), List.of(draft));
    }

    private Article createArticle(ArticleState state) {
        Article created = dataManager.create(Article.class);
        created.setOffice(office);
        created.setTitle("Take-over article");
        created.setAuthor(authorMembership);
        created.setSource(ArticleSource.WRITER);
        created.setState(state);
        created.setProcessInstanceId(PROCESS_INSTANCE_ID);
        return dataManager.save(created);
    }

    private WorkAction createOpenAction(
            WorkActionType type, String taskKey, String taskId, @Nullable Membership holder) {
        WorkAction action = dataManager.create(WorkAction.class);
        action.setSubjectType(com.digitilius.editoriallab.entity.WorkSubjectType.ARTICLE);
        action.setSubjectId(article.getId());
        action.setSubjectTitle(article.getTitle());
        action.setOffice(office);
        action.setActionType(type);
        action.setTaskId(taskId);
        action.setTaskDefinitionKey(taskKey);
        action.setStatus(WorkActionStatus.OPEN);
        action.setMembership(holder);
        action.setCreatedAt(timeSource.now().toOffsetDateTime());
        return dataManager.save(action);
    }

    private void stubGetTask(String taskId, String taskKey, @Nullable String assignee) {
        EngineTask task = new EngineTask(
                taskId,
                null,
                taskKey,
                assignee,
                PROCESS_INSTANCE_ID,
                null,
                office.getId().toString(),
                null);
        when(engineClient.getTask(taskId)).thenReturn(Optional.of(task));
    }

    private Optional<Event> findTakeOverStateChangeEvent() {
        return dataManager.load(Event.class)
                .query("select e from editlab_Event e where e.article.id = :id and e.type = :type")
                .parameter("id", article.getId())
                .parameter("type", EventType.STATE_CHANGED.getId())
                .list()
                .stream()
                .filter(event -> event.getPayload() != null && event.getPayload().contains("take-over"))
                .findFirst();
    }

    private void removeEntity(Object entity) {
        dataManager.save(new SaveContext()
                .removing(entity)
                .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
    }

    private <T> void removeAll(Class<T> type, String entityName, UUID officeId) {
        dataManager.load(type)
                .query("select e from " + entityName + " e where e.office.id = :o")
                .parameter("o", officeId)
                .list()
                .forEach(this::removeEntity);
    }

    private User createUser(String prefix) {
        User user = dataManager.create(User.class);
        user.setUsername(prefix + "-" + System.nanoTime());
        user.setPassword("{noop}secret");
        user.setActive(true);
        return dataManager.save(user);
    }

    private Membership saveMembership(User user, MembershipRole role) {
        Membership membership = dataManager.create(Membership.class);
        membership.setUser(user);
        membership.setOffice(office);
        membership.setRole(role);
        membership.setActive(true);
        return dataManager.save(membership);
    }

    private void grantApiRoles(User user) {
        assignRole(user, MemberRole.CODE, RoleAssignmentRoleType.RESOURCE);
        assignRole(user, IsolationRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
        assignRole(user, OwnArticlesRole.CODE, RoleAssignmentRoleType.RESOURCE);
    }

    private void assignRole(User user, String roleCode) {
        assignRole(user, roleCode, RoleAssignmentRoleType.RESOURCE);
    }

    private void assignRole(User user, String roleCode, String type) {
        RoleAssignmentEntity assignment = dataManager.create(RoleAssignmentEntity.class);
        assignment.setUsername(user.getUsername());
        assignment.setRoleCode(roleCode);
        assignment.setRoleType(type);
        dataManager.save(assignment);
    }
}