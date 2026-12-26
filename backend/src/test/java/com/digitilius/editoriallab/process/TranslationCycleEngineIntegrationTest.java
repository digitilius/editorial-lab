// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.checks.support.FakeLlmGateway;
import com.digitilius.editoriallab.document.PastePlainTextConverter;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckRunStatus;
import com.digitilius.editoriallab.entity.Digest;
import com.digitilius.editoriallab.entity.DigestItem;
import com.digitilius.editoriallab.entity.DigestStatus;
import com.digitilius.editoriallab.entity.Event;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.entity.OfficeProcess;
import com.digitilius.editoriallab.entity.OfficeProcessTrigger;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.SourceDocument;
import com.digitilius.editoriallab.entity.SourceDocumentKind;
import com.digitilius.editoriallab.entity.TranslationMode;
import com.digitilius.editoriallab.entity.WorkActionType;
import com.digitilius.editoriallab.entity.WorkSubjectType;
import com.digitilius.editoriallab.process.worker.TranslationHandlerTestFakes;
import com.digitilius.editoriallab.security.EditorRole;
import com.digitilius.editoriallab.service.AgentIdentityService;
import com.digitilius.editoriallab.sources.url.UrlSourceTextExtractor;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.core.security.SystemAuthenticator;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
@Testcontainers(disabledWithoutDocker = true)
@Import(TranslationHandlerTestFakes.class)
class TranslationCycleEngineIntegrationTest extends AbstractEngineIntegrationTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @Autowired
    TranslationProcessStarter translationProcessStarter;

    @Autowired
    ProcessDeployer processDeployer;

    @Autowired
    ArticleActionService articleActionService;

    @Autowired
    AgentIdentityService agentIdentityService;

    @Autowired
    FakeLlmGateway fakeLlmGateway;

    @MockitoBean
    UrlSourceTextExtractor urlSourceTextExtractor;

    @BeforeEach
    void grantEditor() {
        assignRole(editor, EditorRole.CODE, RoleAssignmentRoleType.RESOURCE);
        assignRole(editor, com.digitilius.editoriallab.security.MemberRole.CODE, RoleAssignmentRoleType.RESOURCE);
        assignRole(editor, com.digitilius.editoriallab.security.IsolationRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
    }

    @Test
    void fullTranslationCycleWithReturnLoopEndsPublished() throws Exception {
        when(urlSourceTextExtractor.extract(anyString()))
                .thenReturn(new UrlSourceTextExtractor.Outcome("English source.", "Title", null));
        fakeLlmGateway.enqueueSuccess(
                "translation.draft.full",
                "{\"document\":{\"type\":\"document\",\"content\":[]},\"plainText\":\"Перевод.\"}",
                null);
        fakeLlmGateway.enqueueSuccess(
                "translation.revise",
                "{\"document\":{\"type\":\"document\",\"content\":[]},\"plainText\":\"Перевод v2.\"}",
                null);

        OfficeProcess officeProcess = dataManager.create(OfficeProcess.class);
        officeProcess.setOffice(office);
        officeProcess.setProcessKey(TranslationCycleProcess.PROCESS_KEY);
        officeProcess.setSubjectType(WorkSubjectType.ARTICLE);
        officeProcess.setTriggerType(OfficeProcessTrigger.MANUAL);
        officeProcess.setActive(true);
        dataManager.save(officeProcess);

        OfficeSettings settings = dataManager.create(OfficeSettings.class);
        settings.setOffice(office);
        settings.setEnabledChecks("typography,style,glossary,requirements");
        dataManager.save(settings);

        agentIdentityService.ensureAgent(office.getId());

        Digest digest = dataManager.create(Digest.class);
        digest.setOffice(office);
        digest.setStatus(DigestStatus.COMPLETED);
        digest.setPeriodStart(OffsetDateTime.now().minusDays(7));
        digest.setPeriodEnd(OffsetDateTime.now());
        digest = dataManager.save(digest);
        DigestItem item = dataManager.create(DigestItem.class);
        item.setDigest(digest);
        item.setTitle("Item");
        item.setSourceUrl("https://example.com/a");
        item.setSelected(true);
        item = dataManager.save(item);

        Article article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Translation IT");
        article.setAuthor(authorMembership);
        article.setDigestItem(item);
        article.setTranslationMode(TranslationMode.FULL);
        article.setSourceLanguage("en");
        article.setWorkingDraft(PastePlainTextConverter.emptyDocumentJson(OBJECT_MAPPER));
        article = dataManager.save(article);
        toRemove.add(article);
        toRemove.add(item);
        toRemove.add(digest);
        toRemove.add(officeProcess);
        toRemove.add(settings);

        processDeployer.ensureDeployed(office.getId());
        translationProcessStarter.startSynchronously(article.getId());

        completeExternalJob(acquireExternalJob(
                TranslationCycleProcess.TOPIC_TRANSLATION_DRAFT, reload(article), TranslationCycleProcess.ELEMENT_ST_DRAFT));
        taskProjection.reconcileArticle(article.getId());
        assertThat(reload(article).getState()).isEqualTo(ArticleState.DRAFT);

        completeExternalJob(acquireExternalJob(
                TranslationCycleProcess.TOPIC_CHECKS_ENQUEUE, reload(article), TranslationCycleProcess.ELEMENT_ST_WAVE1));
        markWaveRunsDone(article.getId(), 1);
        assertThat(engineClient.correlateMessage(
                tenant(),
                article.getId().toString(),
                TranslationCycleProcess.MESSAGE_RUNS_FINISHED,
                Map.of())).isEqualTo(MessageCorrelationResult.DELIVERED);
        taskProjection.reconcileArticle(article.getId());

        assertThat(activeTranslationTask(reload(article), TranslationCycleProcess.TASK_PROOFREAD))
                .isPresent();
        assertThat(reload(article).getState()).isEqualTo(ArticleState.REVIEW);

        articleActionService.perform(
                article.getId(), editor.getId(), ArticleActionService.RETURN, "Tighten intro", null, false);

        completeExternalJob(acquireExternalJob(
                TranslationCycleProcess.TOPIC_TRANSLATION_REVISE,
                reload(article),
                TranslationCycleProcess.ELEMENT_ST_REVISE));
        completeExternalJob(acquireExternalJob(
                TranslationCycleProcess.TOPIC_CHECKS_ENQUEUE, reload(article), TranslationCycleProcess.ELEMENT_ST_WAVE1));
        markWaveRunsDone(article.getId(), 1);
        engineClient.correlateMessage(
                tenant(), article.getId().toString(), TranslationCycleProcess.MESSAGE_RUNS_FINISHED, Map.of());
        taskProjection.reconcileArticle(article.getId());

        articleActionService.perform(
                article.getId(), editor.getId(), ArticleActionService.APPROVE, null, null, false);
        assertThat(reload(article).getState()).isEqualTo(ArticleState.READY_TO_RELEASE);

        articleActionService.perform(
                article.getId(), editor.getId(), ArticleActionService.RETURN, null, null, false);
        taskProjection.reconcileArticle(article.getId());
        assertThat(activeTranslationTask(reload(article), TranslationCycleProcess.TASK_PROOFREAD))
                .isPresent();

        articleActionService.perform(
                article.getId(), editor.getId(), ArticleActionService.APPROVE, null, null, false);
        taskProjection.reconcileArticle(article.getId());

        articleActionService.perform(
                article.getId(), editor.getId(), ArticleActionService.APPROVE, null, null, false);

        completeExternalJob(acquireExternalJob(
                TranslationCycleProcess.TOPIC_PUBLISH_ARTICLE, reload(article), "stPublish"));
        completeExternalJob(acquireExternalJob(
                TranslationCycleProcess.TOPIC_GLOSSARY_APPLY, reload(article), "stGlossary"));
        taskProjection.reconcileArticle(article.getId());

        Article published = reload(article);
        assertThat(published.getState()).isEqualTo(ArticleState.PUBLISHED);
        assertThat(published.getPublishedAt()).isNotNull();
        java.util.UUID articleId = published.getId();
        List<Event> publishedEvents = systemAuthenticator.withSystem(() -> dataManager.load(Event.class)
                .query("select e from editlab_Event e where e.article.id = :id and e.type = :type")
                .parameter("id", articleId)
                .parameter("type", EventType.PUBLISHED.getId())
                .list());
        assertThat(publishedEvents).isNotEmpty();
    }

    private void markWaveRunsDone(java.util.UUID articleId, int wave) {
        List<CheckRun> runs = dataManager.load(CheckRun.class)
                .query("select r from editlab_CheckRun r where r.article.id = :articleId and r.wave = :wave")
                .parameter("articleId", articleId)
                .parameter("wave", wave)
                .list();
        for (CheckRun run : runs) {
            run.setStatus(CheckRunStatus.DONE);
            dataManager.save(run);
        }
    }

    private Optional<EngineTask> activeTranslationTask(Article article, String taskDefinitionKey) {
        return engineClient.tasksOfProcessInstance(reload(article).getProcessInstanceId()).stream()
                .filter(t -> TranslationCycleProcess.actionTypeOf(t.taskDefinitionKey()).isPresent())
                .filter(t -> taskDefinitionKey.equals(t.taskDefinitionKey()))
                .findFirst();
    }
}