// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.translation;

import tools.jackson.databind.ObjectMapper;
import com.digitilius.editoriallab.document.PastePlainTextConverter;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.AuthorKind;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.VersionReason;
import com.digitilius.editoriallab.process.ArticleActionService;
import com.digitilius.editoriallab.process.EngineClient;
import com.digitilius.editoriallab.process.EngineProcessInstance;
import com.digitilius.editoriallab.process.EngineTask;
import com.digitilius.editoriallab.process.TranslationCycleProcess;
import com.digitilius.editoriallab.process.worker.TranslationHandlerTestFakes;
import com.digitilius.editoriallab.service.AgentIdentityService;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import com.digitilius.editoriallab.entity.Event;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.WorkAction;
import io.jmix.core.SaveContext;
import io.jmix.core.security.SystemAuthenticator;
import io.jmix.data.PersistenceHints;
import java.util.UUID;
import io.jmix.core.DataManager;
import io.jmix.core.TimeSource;
import io.jmix.core.security.UserRepository;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@SpringBootTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@Import(TranslationHandlerTestFakes.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
    "main.datasource.url=jdbc:hsqldb:mem:translation_return_comment_it;DB_CLOSE_DELAY=-1"
})
class TranslationReviseReturnCommentTest {

    @Autowired
    ArticleActionService articleActionService;

    @Autowired
    TranslationReviseContextBuilder reviseContextBuilder;

    @Autowired
    DataManager dataManager;

    @Autowired
    SystemAuthenticator systemAuthenticator;

    @Autowired
    UserRepository userRepository;

    @Autowired
    TimeSource timeSource;

    @Autowired
    AgentIdentityService agentIdentityService;

    @MockitoBean
    EngineClient engineClient;

    EditorialOffice office;
    Membership editor;
    User editorUser;
    Article article;

    @BeforeEach
    void setUp() {
        editorUser = (User) userRepository.loadUserByUsername("admin");
        office = dataManager.create(EditorialOffice.class);
        office.setName("Return comment office");
        office.setSlug("return-comment-" + System.nanoTime());
        office = dataManager.save(office);

        editor = dataManager.create(Membership.class);
        editor.setUser(editorUser);
        editor.setOffice(office);
        editor.setRole(MembershipRole.EDITOR);
        editor.setActive(true);
        editor = dataManager.save(editor);

        Membership agentAuthor = agentIdentityService.ensureAgent(office.getId());

        article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Return comment article");
        article.setAuthor(agentAuthor);
        article.setState(ArticleState.REVIEW);
        article.setProcessInstanceId("pi-return");
        article.setWorkingDraft(PastePlainTextConverter.emptyDocumentJson(new ObjectMapper()));
        article = dataManager.save(article);

        when(engineClient.getProcessInstance("pi-return"))
                .thenReturn(Optional.of(new EngineProcessInstance(
                        "pi-return",
                        article.getId().toString(),
                        office.getId().toString(),
                        "translationCycle:1:x",
                        TranslationCycleProcess.PROCESS_KEY,
                        false)));
        when(engineClient.tasksOfProcessInstance(any())).thenReturn(List.of());

        com.digitilius.editoriallab.entity.WorkAction open =
                dataManager.create(com.digitilius.editoriallab.entity.WorkAction.class);
        open.setSubjectType(com.digitilius.editoriallab.entity.WorkSubjectType.ARTICLE);
        open.setSubjectId(article.getId());
        open.setSubjectTitle(article.getTitle());
        open.setOffice(office);
        open.setActionType(com.digitilius.editoriallab.entity.WorkActionType.PROOFREAD);
        open.setTaskId("task-return");
        open.setTaskDefinitionKey(TranslationCycleProcess.TASK_PROOFREAD);
        open.setStatus(com.digitilius.editoriallab.entity.WorkActionStatus.OPEN);
        open.setCreatedAt(timeSource.now().toOffsetDateTime());
        dataManager.save(open);

        EngineTask task = new EngineTask(
                "task-return",
                null,
                TranslationCycleProcess.TASK_PROOFREAD,
                null,
                "pi-return",
                null,
                office.getId().toString(),
                null);
        when(engineClient.getTask("task-return")).thenReturn(Optional.of(task));
    }

    @AfterEach
    void tearDown() {
        systemAuthenticator.withSystem(() -> {
            SaveContext cleanup = new SaveContext().setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true);
            UUID id = article.getId();
            dataManager.load(WorkAction.class)
                    .query("select w from editlab_WorkAction w where w.subjectType = 'ARTICLE' and w.subjectId = :id")
                    .parameter("id", id).list().forEach(cleanup::removing);
            dataManager.load(Event.class)
                    .query("select e from editlab_Event e where e.article.id = :id")
                    .parameter("id", id).list().forEach(cleanup::removing);
            Article fresh = dataManager.load(Article.class).id(id).optional().orElse(null);
            if (fresh != null) {
                fresh.setCurrentVersion(null);
                cleanup.saving(fresh);
            }
            dataManager.save(cleanup);
            SaveContext second = new SaveContext().setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true);
            dataManager.load(TextVersion.class)
                    .query("select v from editlab_TextVersion v where v.article.id = :id")
                    .parameter("id", id).list().forEach(second::removing);
            dataManager.load(Article.class).id(id).optional().ifPresent(second::removing);
            dataManager.save(second);
            TestEventCleanup.prepareOfficeTeardown(dataManager, List.of(office));
            SaveContext officeCleanup = new SaveContext().setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true);
            dataManager.load(Membership.class)
                    .query("select m from editlab_Membership m where m.office.id = :officeId")
                    .parameter("officeId", office.getId()).list().forEach(officeCleanup::removing);
            dataManager.load(EditorialOffice.class).id(office.getId()).optional().ifPresent(officeCleanup::removing);
            dataManager.save(officeCleanup);
            return null;
        });
    }

    @Test
    void proofreadReturnCommentVisibleInReviseContext() {
        articleActionService.perform(
                article.getId(),
                editorUser.getId(),
                ArticleActionService.RETURN,
                "Fix the lede",
                null,
                false);

        String editorNote = ReflectionTestUtils.invokeMethod(reviseContextBuilder, "editorReturnNote", article.getId());
        assertThat(editorNote).isEqualTo("Fix the lede");

        boolean hasHumanHandover = dataManager.loadValue(
                        "select count(v) from editlab_TextVersion v where v.article.id = :articleId "
                                + "and v.authorKind = :human and v.reason = :handover",
                        Long.class)
                .parameter("articleId", article.getId())
                .parameter("human", AuthorKind.HUMAN.getId())
                .parameter("handover", VersionReason.HANDOVER.getId())
                .one() > 0;
        assertThat(hasHumanHandover).isTrue();
    }
}