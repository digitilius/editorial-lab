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
import com.digitilius.editoriallab.entity.VersionReason;
import com.digitilius.editoriallab.entity.WorkAction;
import com.digitilius.editoriallab.entity.WorkActionStatus;
import com.digitilius.editoriallab.entity.WorkActionType;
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
import io.jmix.core.TimeSource;
import io.jmix.core.security.UserRepository;
import io.jmix.data.PersistenceHints;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.lang.Nullable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ArticleActionRejectTest {

    private static final String PASSWORD = "secret";
    private static final String PROCESS_INSTANCE_ID = "pi-reject-test";
    private static final String DRAFT_TASK_ID = "draft-task-1";
    private static final String REVIEW_TASK_ID = "review-task-1";
    private static final String VERIFY_TASK_ID = "verify-task-1";
    private static final String RELEASE_TASK_ID = "release-task-1";
    private static final String REJECT_REASON = "Не подходит по теме";

    @Autowired
    ArticleActionService articleActionService;

    @Autowired
    DataManager dataManager;

    @Autowired
    TimeSource timeSource;

    @Autowired
    UserRepository userRepository;

    @Autowired
    ObjectMapper objectMapper;

    @MockitoBean
    EngineClient engineClient;

    @Value("${local.server.port}")
    int port;

    EditorialOffice office;
    Article article;
    WorkAction openAction;
    Membership editorMembership;
    Membership authorMembership;
    Membership otherEditorMembership;
    User editorUser;
    User authorUser;
    User otherEditorUser;

    @BeforeEach
    void seedUsersAndOffice() {
        office = dataManager.create(EditorialOffice.class);
        office.setName("Reject action office");
        office.setSlug("reject-action-" + System.nanoTime());
        office = dataManager.save(office);

        authorUser = createUser("reject-author");
        editorUser = createUser("reject-editor");
        otherEditorUser = createUser("reject-editor-other");
        authorMembership = saveMembership(authorUser, MembershipRole.AUTHOR);
        editorMembership = saveMembership(editorUser, MembershipRole.EDITOR);
        otherEditorMembership = saveMembership(otherEditorUser, MembershipRole.EDITOR);
        grantApiRoles(authorUser);
        grantApiRoles(editorUser);
        grantApiRoles(otherEditorUser);
        assignRole(editorUser, EditorRole.CODE);
        assignRole(otherEditorUser, EditorRole.CODE);
    }

    @AfterEach
    void cleanup() {
        TestEventCleanup.deleteForOffices(dataManager, List.of(office));
        UUID officeId = office.getId();
        removeAll(com.digitilius.editoriallab.entity.ReleaseDecision.class, "editlab_ReleaseDecision", officeId);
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
        for (User user : List.of(authorUser, editorUser, otherEditorUser)) {
            dataManager.load(RoleAssignmentEntity.class)
                    .query("select e from sec_RoleAssignmentEntity e where e.username = :u")
                    .parameter("u", user.getUsername())
                    .list()
                    .forEach(this::removeEntity);
        }
        removeAll(Membership.class, "editlab_Membership", officeId);
        removeEntity(authorUser);
        removeEntity(editorUser);
        removeEntity(otherEditorUser);
        removeEntity(office);
    }

    @Test
    void rejectFromDraft_correlatesMessageAndPersistsRejection() {
        seedDraftArticle();
        when(engineClient.correlateMessage(
                        eq(office.getId().toString()),
                        eq(article.getId().toString()),
                        eq(ArticleCycleProcess.MESSAGE_REJECT_REQUESTED),
                        eq(Map.of())))
                .thenReturn(MessageCorrelationResult.DELIVERED);
        stubFinishedRejectedReconcile();

        articleActionService.perform(
                article.getId(), editorUser.getId(), ArticleActionService.REJECT, null, REJECT_REASON, false);

        verify(engineClient)
                .correlateMessage(
                        office.getId().toString(),
                        article.getId().toString(),
                        ArticleCycleProcess.MESSAGE_REJECT_REQUESTED,
                        Map.of());
        verify(engineClient, never()).claim(anyString(), anyString());
        verify(engineClient, never()).complete(anyString(), any());

        Article updated = reloadArticle();
        assertThat(updated.getRejectReason()).isEqualTo(REJECT_REASON);
        assertThat(updated.getRejectedBy().getId()).isEqualTo(editorMembership.getId());
        assertThat(updated.getState()).isEqualTo(ArticleState.REJECTED);

        Event rejected = findRejectedEvent();
        assertThat(rejected.getPayload()).contains(REJECT_REASON);
        assertThat(rejected.getPayload()).contains("\"from\":" + ArticleState.DRAFT.getId());

        WorkAction action = reloadOpenAction();
        assertThat(action.getStatus()).isEqualTo(WorkActionStatus.DONE);
    }

    @Test
    void rejectFromDraft_authorGetsDisabledButtonAndPerformForbidden() {
        seedDraftArticle();

        ArticleActionService.Panel panel = articleActionService.panel(article.getId(), authorUser.getId());
        assertThat(panel.buttons()).anySatisfy(button -> {
            assertThat(button.action()).isEqualTo(ArticleActionService.REJECT);
            assertThat(button.enabled()).isFalse();
        });

        assertThatThrownBy(() -> articleActionService.perform(
                        article.getId(), authorUser.getId(), ArticleActionService.REJECT, null, REJECT_REASON, false))
                .isInstanceOf(AccessDeniedException.class);
        verify(engineClient, never()).correlateMessage(any(), any(), any(), any());
    }

    @Test
    void rejectFromDraft_blankReason_noEngineCall() {
        seedDraftArticle();

        assertThatThrownBy(() -> articleActionService.perform(
                        article.getId(), editorUser.getId(), ArticleActionService.REJECT, null, "  ", false))
                .isInstanceOf(OverrideReasonRequiredException.class);

        verify(engineClient, never()).correlateMessage(any(), any(), any(), any());
        verify(engineClient, never()).complete(anyString(), any());
        verify(engineClient, never()).claim(anyString(), anyString());
    }

    @Test
    void rejectFromDraft_noWaitingExecution_notAvailable() {
        seedDraftArticle();
        when(engineClient.correlateMessage(any(), any(), any(), any()))
                .thenReturn(MessageCorrelationResult.NO_WAITING_EXECUTION);

        assertThatThrownBy(() -> articleActionService.perform(
                        article.getId(),
                        editorUser.getId(),
                        ArticleActionService.REJECT,
                        null,
                        REJECT_REASON,
                        false))
                .isInstanceOfSatisfying(
                        ProcessActionException.class,
                        e -> assertThat(e.getReason()).isEqualTo(ProcessActionException.Reason.NOT_AVAILABLE));

        assertThat(reloadArticle().getRejectReason()).isNull();
        assertThat(findRejectedEventOptional()).isEmpty();
    }

    @Test
    void rejectFromDraft_noProcessInstance_notAvailable() {
        seedDraftArticle();
        when(engineClient.correlateMessage(any(), any(), any(), any()))
                .thenReturn(MessageCorrelationResult.NO_PROCESS_INSTANCE);

        assertThatThrownBy(() -> articleActionService.perform(
                        article.getId(),
                        editorUser.getId(),
                        ArticleActionService.REJECT,
                        null,
                        REJECT_REASON,
                        false))
                .isInstanceOfSatisfying(
                        ProcessActionException.class,
                        e -> assertThat(e.getReason()).isEqualTo(ProcessActionException.Reason.NOT_AVAILABLE));

        assertThat(reloadArticle().getRejectReason()).isNull();
    }

    @Test
    void rejectFromDraft_engineException_unavailable() {
        seedDraftArticle();
        when(engineClient.correlateMessage(any(), any(), any(), any()))
                .thenThrow(new EngineUnavailableException("down", null));

        assertThatThrownBy(() -> articleActionService.perform(
                        article.getId(),
                        editorUser.getId(),
                        ArticleActionService.REJECT,
                        null,
                        REJECT_REASON,
                        false))
                .isInstanceOfSatisfying(
                        ProcessActionException.class,
                        e -> assertThat(e.getReason()).isEqualTo(ProcessActionException.Reason.ENGINE_UNAVAILABLE));
    }

    @Test
    void rejectFromReview_completesWithRejectDecision() {
        seedReviewArticle(null, null);
        org.mockito.Mockito.doNothing().when(engineClient).claim(REVIEW_TASK_ID, editorMembership.getId().toString());
        org.mockito.Mockito.doNothing()
                .when(engineClient)
                .complete(REVIEW_TASK_ID, Map.of(ArticleCycleProcess.VAR_REVIEW_DECISION, "reject"));
        stubFinishedRejectedReconcile();

        articleActionService.perform(
                article.getId(), editorUser.getId(), ArticleActionService.REJECT, null, REJECT_REASON, false);

        verify(engineClient).claim(REVIEW_TASK_ID, editorMembership.getId().toString());
        verify(engineClient)
                .complete(REVIEW_TASK_ID, Map.of(ArticleCycleProcess.VAR_REVIEW_DECISION, "reject"));
        verify(engineClient, never()).correlateMessage(any(), any(), any(), any());

        Article updated = reloadArticle();
        assertThat(updated.getRejectReason()).isEqualTo(REJECT_REASON);
        assertThat(updated.getRejectedBy().getId()).isEqualTo(editorMembership.getId());
        assertThat(updated.getState()).isEqualTo(ArticleState.REJECTED);
        assertThat(findRejectedEvent()).isNotNull();
    }

    @Test
    void rejectFromReview_takenWhenOtherEditorHoldsTask() {
        seedReviewArticle(otherEditorMembership, otherEditorMembership.getId().toString());

        assertThatThrownBy(() -> articleActionService.perform(
                        article.getId(),
                        editorUser.getId(),
                        ArticleActionService.REJECT,
                        null,
                        REJECT_REASON,
                        false))
                .isInstanceOfSatisfying(
                        ProcessActionException.class,
                        e -> assertThat(e.getReason()).isEqualTo(ProcessActionException.Reason.TAKEN));

        verify(engineClient, never()).complete(anyString(), any());
    }

    @Test
    void rejectFromVerify_notAvailable_noEngine() {
        seedVerifyArticle();
        stubGetTask(VERIFY_TASK_ID, ArticleCycleProcess.TASK_VERIFY, null);

        assertThatThrownBy(() -> articleActionService.perform(
                        article.getId(),
                        editorUser.getId(),
                        ArticleActionService.REJECT,
                        null,
                        REJECT_REASON,
                        false))
                .isInstanceOfSatisfying(
                        ProcessActionException.class,
                        e -> assertThat(e.getReason()).isEqualTo(ProcessActionException.Reason.NOT_AVAILABLE));

        verify(engineClient, never()).correlateMessage(any(), any(), any(), any());
        verify(engineClient, never()).complete(anyString(), any());
    }

    @Test
    void rejectFromRelease_notAvailable_noEngine() {
        seedReleaseArticle();
        stubGetTask(RELEASE_TASK_ID, ArticleCycleProcess.TASK_RELEASE, null);

        assertThatThrownBy(() -> articleActionService.perform(
                        article.getId(),
                        editorUser.getId(),
                        ArticleActionService.REJECT,
                        null,
                        REJECT_REASON,
                        false))
                .isInstanceOfSatisfying(
                        ProcessActionException.class,
                        e -> assertThat(e.getReason()).isEqualTo(ProcessActionException.Reason.NOT_AVAILABLE));
    }

    @Test
    void panelShowsRejectOnDraftAndReview() {
        seedDraftArticle();
        ArticleActionService.Panel draftPanel = articleActionService.panel(article.getId(), editorUser.getId());
        assertThat(draftPanel.buttons()).anySatisfy(button -> {
            assertThat(button.action()).isEqualTo(ArticleActionService.REJECT);
            assertThat(button.label()).isEqualTo("Отклонить");
            assertThat(button.requiresReason()).isTrue();
            assertThat(button.enabled()).isTrue();
        });

        seedReviewArticle(null, null);
        ArticleActionService.Panel reviewPanel = articleActionService.panel(article.getId(), editorUser.getId());
        assertThat(reviewPanel.buttons()).anySatisfy(button -> {
            assertThat(button.action()).isEqualTo(ArticleActionService.REJECT);
            assertThat(button.requiresReason()).isTrue();
        });

        seedVerifyArticle();
        ArticleActionService.Panel verifyPanel = articleActionService.panel(article.getId(), editorUser.getId());
        assertThat(verifyPanel.buttons().stream().map(ArticleActionService.Button::action))
                .doesNotContain(ArticleActionService.REJECT);

        seedReleaseArticle();
        ArticleActionService.Panel releasePanel = articleActionService.panel(article.getId(), editorUser.getId());
        assertThat(releasePanel.buttons().stream().map(ArticleActionService.Button::action))
                .doesNotContain(ArticleActionService.REJECT);
    }

    @Test
    void rejectBlankReason_returns400OverHttp() throws Exception {
        seedDraftArticle();
        PkceTestClient client = new PkceTestClient(port, objectMapper);
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        String path = "/api/v1/articles/" + article.getId() + "/actions/reject";

        HttpResponse<String> response = client.postJson(path, token, "{\"reason\":\" \"}");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(client.readProblem(response).get("code").asString()).isEqualTo("VALIDATION");
        assertThat(client.readProblem(response).get("errors").get(0).get("pointer").asString()).isEqualTo("reason");
        OpenApiResponseValidator.assertValidPost(path.substring("/api/v1".length()), response);
        verify(engineClient, never()).correlateMessage(any(), any(), any(), any());
    }

    private void seedDraftArticle() {
        article = createArticle(ArticleState.DRAFT);
        openAction = createOpenAction(
                WorkActionType.SELF_CHECK, ArticleCycleProcess.TASK_DRAFT, DRAFT_TASK_ID, authorMembership);
        stubGetTask(DRAFT_TASK_ID, ArticleCycleProcess.TASK_DRAFT, authorMembership.getId().toString());
    }

    private void seedReviewArticle(@Nullable Membership actionHolder, @Nullable String taskAssignee) {
        article = createArticle(ArticleState.REVIEW);
        openAction = createOpenAction(WorkActionType.REVIEW, ArticleCycleProcess.TASK_REVIEW, REVIEW_TASK_ID, actionHolder);
        stubGetTask(REVIEW_TASK_ID, ArticleCycleProcess.TASK_REVIEW, taskAssignee);
    }

    private void seedVerifyArticle() {
        article = createArticle(ArticleState.MEANING_CLOSED);
        TextVersion version = dataManager.create(TextVersion.class);
        version.setArticle(article);
        version.setOffice(office);
        version.setNumber(1);
        version.setReason(VersionReason.MANUAL);
        version.setDocument("{}");
        version.setPlainText("text");
        version.setCommittedBy(editorMembership);
        version.setHash("a".repeat(64));
        version = dataManager.save(version);
        article.setCurrentVersion(version);
        article = dataManager.save(article);

        openAction = createOpenAction(
                WorkActionType.CLOSE_MEANING, ArticleCycleProcess.TASK_VERIFY, VERIFY_TASK_ID, null);
    }

    private void seedReleaseArticle() {
        article = createArticle(ArticleState.READY_TO_RELEASE);
        openAction = createOpenAction(WorkActionType.RELEASE, ArticleCycleProcess.TASK_RELEASE, RELEASE_TASK_ID, null);
    }

    private Article createArticle(ArticleState state) {
        Article created = dataManager.create(Article.class);
        created.setOffice(office);
        created.setTitle("Reject article");
        created.setAuthor(authorMembership);
        created.setSource(ArticleSource.PASTE);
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

    private void stubFinishedRejectedReconcile() {
        when(engineClient.tasksOfProcessInstance(PROCESS_INSTANCE_ID)).thenReturn(List.of());
        when(engineClient.getHistoricProcessInstance(PROCESS_INSTANCE_ID))
                .thenReturn(Optional.of(new EngineHistoricProcessInstance(
                        PROCESS_INSTANCE_ID,
                        article.getId().toString(),
                        office.getId().toString(),
                        ArticleCycleProcess.PROCESS_KEY,
                        null,
                        Instant.parse("2026-12-20T12:00:00Z"),
                        ArticleCycleProcess.END_REJECTED,
                        null)));
    }

    private Article reloadArticle() {
        return dataManager.load(Article.class).id(article.getId()).one();
    }

    private WorkAction reloadOpenAction() {
        return dataManager.load(WorkAction.class).id(openAction.getId()).one();
    }

    private Event findRejectedEvent() {
        return findRejectedEventOptional().orElseThrow();
    }

    private Optional<Event> findRejectedEventOptional() {
        return dataManager.load(Event.class)
                .query("select e from editlab_Event e where e.article.id = :id and e.type = :type")
                .parameter("id", article.getId())
                .parameter("type", EventType.REJECTED.getId())
                .optional();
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
        user.setPassword("{noop}" + PASSWORD);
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
