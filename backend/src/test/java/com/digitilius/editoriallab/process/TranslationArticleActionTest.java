// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.TextVersion;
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
import io.jmix.core.security.SystemAuthenticator;
import io.jmix.data.PersistenceHints;
import io.jmix.core.TimeSource;
import io.jmix.core.security.UserRepository;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
import java.time.OffsetDateTime;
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
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class TranslationArticleActionTest {

    private static final String PROCESS_INSTANCE_ID = "translation-pi-1";
    private static final String PROOFREAD_TASK_ID = "proofread-task";
    private static final String MVP_RELEASE_TASK_ID = "mvp-release-task";

    @Autowired
    ArticleActionService articleActionService;

    @Autowired
    DataManager dataManager;

    @Autowired
    SystemAuthenticator systemAuthenticator;

    @Autowired
    TimeSource timeSource;

    @Autowired
    UserRepository userRepository;

    @MockitoBean
    EngineClient engineClient;

    EditorialOffice office;
    Membership editor;
    Membership author;
    User editorUser;
    Article translationArticle;
    Article mvpArticle;

    @BeforeEach
    void setUp() {
        office = dataManager.create(EditorialOffice.class);
        office.setName("Translation action office");
        office.setSlug("tr-action-" + System.nanoTime());
        office = dataManager.save(office);

        editorUser = createUser("tr-action-editor");
        User authorUser = createUser("tr-action-author");
        editor = saveMembership(editorUser, MembershipRole.EDITOR);
        author = saveMembership(authorUser, MembershipRole.AUTHOR);
        grantApiRoles(editorUser);
        grantApiRoles(authorUser);
        assignRole(editorUser, EditorRole.CODE);

        translationArticle = dataManager.create(Article.class);
        translationArticle.setOffice(office);
        translationArticle.setTitle("Translation");
        translationArticle.setAuthor(author);
        translationArticle.setState(ArticleState.REVIEW);
        translationArticle.setSource(ArticleSource.PASTE);
        translationArticle.setProcessInstanceId(PROCESS_INSTANCE_ID);
        translationArticle = dataManager.save(translationArticle);

        mvpArticle = dataManager.create(Article.class);
        mvpArticle.setOffice(office);
        mvpArticle.setTitle("MVP");
        mvpArticle.setAuthor(author);
        mvpArticle.setState(ArticleState.READY_TO_RELEASE);
        mvpArticle.setSource(ArticleSource.PASTE);
        mvpArticle.setProcessInstanceId("mvp-pi");
        mvpArticle = dataManager.save(mvpArticle);

        when(engineClient.getProcessInstance(PROCESS_INSTANCE_ID))
                .thenReturn(Optional.of(new EngineProcessInstance(
                        PROCESS_INSTANCE_ID,
                        translationArticle.getId().toString(),
                        office.getId().toString(),
                        "translationCycle:1:x",
                        TranslationCycleProcess.PROCESS_KEY,
                        false)));
        when(engineClient.getProcessInstance("mvp-pi"))
                .thenReturn(Optional.of(new EngineProcessInstance(
                        "mvp-pi",
                        mvpArticle.getId().toString(),
                        office.getId().toString(),
                        "mvpArticleCycle:1:x",
                        ArticleCycleProcess.PROCESS_KEY,
                        false)));
        when(engineClient.tasksOfProcessInstance(any())).thenReturn(List.of());
    }

    @AfterEach
    void tearDown() {
        systemAuthenticator.withSystem(() -> {
            SaveContext cleanup = new SaveContext().setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true);
            for (Article article : List.of(translationArticle, mvpArticle)) {
                dataManager.load(WorkAction.class)
                        .query("select w from editlab_WorkAction w where w.subjectType = 'ARTICLE' "
                                + "and w.subjectId = :id")
                        .parameter("id", article.getId())
                        .list()
                        .forEach(cleanup::removing);
                dataManager.load(com.digitilius.editoriallab.entity.Event.class)
                        .query("select e from editlab_Event e where e.article.id = :id")
                        .parameter("id", article.getId())
                        .list()
                        .forEach(cleanup::removing);
                dataManager.load(TextVersion.class)
                        .query("select v from editlab_TextVersion v where v.article.id = :id")
                        .parameter("id", article.getId())
                        .list()
                        .forEach(cleanup::removing);
                dataManager.load(Article.class).id(article.getId()).optional().ifPresent(cleanup::removing);
            }
            dataManager.save(cleanup);
            TestEventCleanup.prepareOfficeTeardown(dataManager, List.of(office));
            SaveContext officeCleanup = new SaveContext().setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true);
            dataManager.load(Membership.class)
                    .query("select m from editlab_Membership m where m.office.id = :id")
                    .parameter("id", office.getId())
                    .list()
                    .forEach(officeCleanup::removing);
            dataManager.load(EditorialOffice.class).id(office.getId()).optional().ifPresent(officeCleanup::removing);
            dataManager.save(officeCleanup);
            return null;
        });
    }

    @Test
    void translationProofreadPanelOffersApproveAndReturn() {
        openAction(translationArticle, WorkActionType.PROOFREAD, TranslationCycleProcess.TASK_PROOFREAD, PROOFREAD_TASK_ID);
        stubTask(PROOFREAD_TASK_ID, TranslationCycleProcess.TASK_PROOFREAD, null);

        var panel = articleActionService.panel(translationArticle.getId(), editorUser.getId());
        assertThat(panel.buttons()).extracting(ArticleActionService.Button::action)
                .containsExactly(ArticleActionService.APPROVE, ArticleActionService.RETURN);
    }

    @Test
    void mvpReleasePanelStillOffersPublishOnly() {
        openAction(mvpArticle, WorkActionType.RELEASE, ArticleCycleProcess.TASK_RELEASE, MVP_RELEASE_TASK_ID);
        stubTask(MVP_RELEASE_TASK_ID, ArticleCycleProcess.TASK_RELEASE, null);

        var panel = articleActionService.panel(mvpArticle.getId(), editorUser.getId());
        assertThat(panel.buttons()).extracting(ArticleActionService.Button::action)
                .containsExactly(ArticleActionService.PUBLISH);
    }

    @Test
    void approveOnProofreadCompletesWithVariable() {
        openAction(translationArticle, WorkActionType.PROOFREAD, TranslationCycleProcess.TASK_PROOFREAD, PROOFREAD_TASK_ID);
        EngineTask task = stubTask(PROOFREAD_TASK_ID, TranslationCycleProcess.TASK_PROOFREAD, null);

        articleActionService.perform(
                translationArticle.getId(),
                editorUser.getId(),
                ArticleActionService.APPROVE,
                null,
                null,
                false);

        verify(engineClient).complete(eq(task.id()), eq(Map.of(TranslationCycleProcess.VAR_PROOFREAD_DECISION, "approve")));
    }

    @Test
    void returnOnProofreadCompletesWithVariable() {
        openAction(translationArticle, WorkActionType.PROOFREAD, TranslationCycleProcess.TASK_PROOFREAD, PROOFREAD_TASK_ID);
        EngineTask task = stubTask(PROOFREAD_TASK_ID, TranslationCycleProcess.TASK_PROOFREAD, null);

        articleActionService.perform(
                translationArticle.getId(),
                editorUser.getId(),
                ArticleActionService.RETURN,
                "Please fix glossary",
                null,
                false);

        verify(engineClient).complete(eq(task.id()), eq(Map.of(TranslationCycleProcess.VAR_PROOFREAD_DECISION, "return")));
    }

    private User createUser(String prefix) {
        User user = dataManager.create(User.class);
        user.setUsername(prefix + "-" + System.nanoTime());
        user.setPassword("{noop}secret");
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
        saveRole(user, MemberRole.CODE, RoleAssignmentRoleType.RESOURCE);
        saveRole(user, IsolationRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
        saveRole(user, OwnArticlesRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
    }

    private void assignRole(User user, String code) {
        saveRole(user, code, RoleAssignmentRoleType.RESOURCE);
    }

    private void saveRole(User user, String code, String type) {
        RoleAssignmentEntity assignment = dataManager.create(RoleAssignmentEntity.class);
        assignment.setUsername(user.getUsername());
        assignment.setRoleCode(code);
        assignment.setRoleType(type);
        dataManager.save(assignment);
    }

    private void openAction(Article article, WorkActionType type, String taskKey, String taskId) {
        WorkAction open = dataManager.create(WorkAction.class);
        open.setSubjectType(com.digitilius.editoriallab.entity.WorkSubjectType.ARTICLE);
        open.setSubjectId(article.getId());
        open.setSubjectTitle(article.getTitle());
        open.setOffice(office);
        open.setActionType(type);
        open.setTaskId(taskId);
        open.setTaskDefinitionKey(taskKey);
        open.setStatus(WorkActionStatus.OPEN);
        open.setCreatedAt(timeSource.now().toOffsetDateTime());
        dataManager.save(open);
    }

    private EngineTask stubTask(String taskId, String taskKey, String assignee) {
        EngineTask task = new EngineTask(
                taskId, null, taskKey, assignee, PROCESS_INSTANCE_ID, null, office.getId().toString(), null);
        when(engineClient.getTask(taskId)).thenReturn(Optional.of(task));
        return task;
    }
}