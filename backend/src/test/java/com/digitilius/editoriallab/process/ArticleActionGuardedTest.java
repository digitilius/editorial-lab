// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Event;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingStatus;
import com.digitilius.editoriallab.entity.FindingType;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.ReleaseDecision;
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
import com.digitilius.editoriallab.service.DraftConflictException;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.OpenApiResponseValidator;
import com.digitilius.editoriallab.test_support.PkceTestClient;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import io.jmix.core.TimeSource;
import io.jmix.core.security.UserRepository;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
import java.util.List;
import java.util.UUID;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.net.http.HttpResponse;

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
class ArticleActionGuardedTest {

    private static final String PASSWORD = "secret";
    private static final String TASK_ID = "verify-task-1";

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
    TextVersion version;
    Membership editorMembership;
    Membership authorMembership;
    User editorUser;
    User authorUser;
    WorkAction verifyAction;

    @BeforeEach
    void seed() {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = dataManager.create(EditorialOffice.class);
        office.setName("Action guard office");
        office.setSlug("action-guard-" + System.nanoTime());
        office = dataManager.save(office);

        authorUser = createUser("action-guard-author");
        editorUser = createUser("action-guard-editor");
        authorMembership = saveMembership(authorUser, MembershipRole.AUTHOR);
        editorMembership = saveMembership(editorUser, MembershipRole.EDITOR);
        grantApiRoles(authorUser);
        grantApiRoles(editorUser);
        assignRole(editorUser, EditorRole.CODE);

        article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Guarded article");
        article.setAuthor(authorMembership);
        article.setSource(ArticleSource.PASTE);
        article.setState(ArticleState.MEANING_CLOSED);
        article.setProcessInstanceId(null);
        article = dataManager.save(article);

        version = dataManager.create(TextVersion.class);
        version.setArticle(article);
        version.setOffice(office);
        version.setNumber(1);
        version.setReason(VersionReason.MANUAL);
        version.setDocument("{}");
        version.setPlainText("text");
        version.setCommittedBy(editorMembership);
        version.setHash("c".repeat(64));
        version = dataManager.save(version);
        article.setCurrentVersion(version);
        article = dataManager.save(article);

        verifyAction = dataManager.create(WorkAction.class);
        verifyAction.setSubjectType(com.digitilius.editoriallab.entity.WorkSubjectType.ARTICLE);
        verifyAction.setSubjectId(article.getId());
        verifyAction.setSubjectTitle(article.getTitle());
        verifyAction.setOffice(office);
        verifyAction.setActionType(WorkActionType.CLOSE_MEANING);
        verifyAction.setTaskId(TASK_ID);
        verifyAction.setTaskDefinitionKey(ArticleCycleProcess.TASK_VERIFY);
        verifyAction.setStatus(WorkActionStatus.OPEN);
        verifyAction.setCreatedAt(timeSource.now().toOffsetDateTime());
        verifyAction = dataManager.save(verifyAction);

        stubEngineTask(ArticleCycleProcess.TASK_VERIFY, null);
    }

    @AfterEach
    void cleanup() {
        TestEventCleanup.deleteForOffices(dataManager, List.of(office));
        UUID officeId = office.getId();
        removeAll(com.digitilius.editoriallab.entity.ReleaseDecision.class, "editlab_ReleaseDecision", officeId);
        removeAll(Finding.class, "editlab_Finding", officeId);
        removeAll(WorkAction.class, "editlab_WorkAction", officeId);
        dataManager.load(Article.class).id(article.getId()).optional().ifPresent(loaded -> {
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

    @Test
    void readyBlockedThrowsWithoutEngineComplete() {
        saveMandatoryFinding();

        assertThatThrownBy(() -> articleActionService.perform(
                        article.getId(), editorUser.getId(), ArticleActionService.READY, null, null, false))
                .isInstanceOf(TransitionBlockedException.class);

        verify(engineClient, never()).complete(anyString(), any());
        verify(engineClient, never()).claim(anyString(), anyString());
    }

    @Test
    void overrideWithoutReasonFailsValidation() {
        saveMandatoryFinding();

        assertThatThrownBy(() -> articleActionService.perform(
                        article.getId(), editorUser.getId(), ArticleActionService.READY, null, "  ", true))
                .isInstanceOf(OverrideReasonRequiredException.class);
    }

    @Test
    void overrideByAuthorFailsRoleCheck() {
        saveMandatoryFinding();

        assertThatThrownBy(() -> articleActionService.perform(
                        article.getId(), authorUser.getId(), ArticleActionService.READY, null, "reason", true))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void readyWithOverridePersistsReleaseDecisionAndOverrideEvent() {
        saveMandatoryFinding();
        org.mockito.Mockito.doNothing().when(engineClient).complete(eq(TASK_ID), eq(Map.of()));

        articleActionService.perform(
                article.getId(), editorUser.getId(), ArticleActionService.READY, null, "осознанно", true);

        verify(engineClient).complete(TASK_ID, Map.of());
        ReleaseDecision decision = dataManager.load(ReleaseDecision.class)
                .query("select d from editlab_ReleaseDecision d where d.article.id = :articleId")
                .parameter("articleId", article.getId())
                .optional()
                .orElseThrow();
        assertThat(decision.getComment()).isEqualTo("осознанно");

        List<Event> events = dataManager.load(Event.class)
                .query("select e from editlab_Event e where e.article.id = :id and e.type = :type")
                .parameter("id", article.getId())
                .parameter("type", EventType.STATE_CHANGED.getId())
                .list();
        assertThat(events).isNotEmpty();
        assertThat(events.getFirst().getPayload()).contains("осознанно");
    }

    @Test
    void publishDirtyDraftRejectedBeforeEngine() {
        article.setWorkingDraftDirty(true);
        dataManager.save(article);
        switchToReleaseTask();

        assertThatThrownBy(() -> articleActionService.perform(
                        article.getId(), editorUser.getId(), ArticleActionService.PUBLISH, null, null, false))
                .isInstanceOf(DraftConflictException.class);

        verify(engineClient, never()).complete(anyString(), any());
    }

    @Test
    void panelOnVerifyShowsReadyWithBlockers() {
        saveMandatoryFinding();

        ArticleActionService.Panel panel = articleActionService.panel(article.getId(), editorUser.getId());

        assertThat(panel.blockers()).isNotEmpty();
        assertThat(panel.buttons()).anySatisfy(button -> {
            assertThat(button.action()).isEqualTo(ArticleActionService.READY);
            assertThat(button.label()).isEqualTo("Готов к выпуску");
            assertThat(button.canOverride()).isTrue();
            assertThat(button.enabled()).isTrue();
        });
    }

    @Test
    void authorSeesReadyDisabledOnVerify() {
        ArticleActionService.Panel panel = articleActionService.panel(article.getId(), authorUser.getId());
        assertThat(panel.buttons()).anySatisfy(button -> {
            assertThat(button.action()).isEqualTo(ArticleActionService.READY);
            assertThat(button.enabled()).isFalse();
        });
    }

    @Test
    void readyBlockedReturns422WithBlockersOverHttp() throws Exception {
        saveMandatoryFinding();
        PkceTestClient client = new PkceTestClient(port, objectMapper);
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        String path = "/api/v1/articles/" + article.getId() + "/actions/ready";

        HttpResponse<String> response = client.postJson(path, token, "{}");

        assertThat(response.statusCode()).isEqualTo(422);
        assertThat(client.readProblem(response).get("code").asString()).isEqualTo("TRANSITION_BLOCKED");
        assertThat(client.readProblem(response).get("blockers")).isNotEmpty();
        OpenApiResponseValidator.assertValidPost(path.substring("/api/v1".length()), response);
        verify(engineClient, never()).complete(anyString(), any());
    }

    private void switchToReleaseTask() {
        verifyAction = dataManager.load(WorkAction.class).id(verifyAction.getId()).one();
        verifyAction.setActionType(WorkActionType.RELEASE);
        verifyAction.setTaskDefinitionKey(ArticleCycleProcess.TASK_RELEASE);
        verifyAction.setTaskId("release-task-1");
        verifyAction = dataManager.save(verifyAction);
        article = dataManager.load(Article.class).id(article.getId()).one();
        article.setState(ArticleState.READY_TO_RELEASE);
        article = dataManager.save(article);
        stubEngineTask(ArticleCycleProcess.TASK_RELEASE, null);
    }

    private void stubEngineTask(String taskKey, String assignee) {
        EngineTask task = new EngineTask(
                verifyAction.getTaskId(),
                null,
                taskKey,
                assignee,
                "pi-1",
                null,
                office.getId().toString(),
                null);
        when(engineClient.getTask(verifyAction.getTaskId())).thenReturn(Optional.of(task));
    }

    private void saveMandatoryFinding() {
        Finding finding = dataManager.create(Finding.class);
        finding.setArticle(article);
        finding.setOffice(office);
        finding.setType(FindingType.REQUIREMENT);
        finding.setSeverity(FindingSeverity.MANDATORY);
        finding.setStatus(FindingStatus.OPEN);
        finding.setTitle("Must fix");
        finding.setAutoFix(false);
        finding.setPlaceNotFound(false);
        finding.setNeedsRecheck(false);
        dataManager.save(finding);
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
