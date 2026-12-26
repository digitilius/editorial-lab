// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.BasicEntity;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckRunStatus;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.VersionReason;
import com.digitilius.editoriallab.process.ArticleCycleProcess;
import com.digitilius.editoriallab.process.EngineClient;
import com.digitilius.editoriallab.process.EngineProcessInstance;
import com.digitilius.editoriallab.process.TranslationCycleProcess;
import com.digitilius.editoriallab.process.EngineExternalJob;
import com.digitilius.editoriallab.process.EngineProperties;
import com.digitilius.editoriallab.process.MessageCorrelationResult;
import com.digitilius.editoriallab.service.DraftConflictException;
import com.digitilius.editoriallab.service.Step38CheckRunServiceTest;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.security.UserRepository;
import io.jmix.data.PersistenceHints;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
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
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Import(Step38CheckRunServiceTest.StubCheckBlocksConfiguration.class)
@TestPropertySource(
        properties = {
            "db-scheduler.enabled=true",
            "db-scheduler.polling-interval=PT1H",
            "db-scheduler.threads=1"
        })
class ChecksEnqueueHandlerTest {

    @Autowired
    ChecksEnqueueHandler handler;

    @Autowired
    EngineWorkerProperties workerProperties;

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    @Autowired
    com.digitilius.editoriallab.document.DocumentProcessor documentProcessor;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    EngineProperties engineProperties;

    @MockitoBean
    EngineClient engineClient;

    EditorialOffice office;
    EditorialOffice otherOffice;
    Membership membership;
    Article article;
    TextVersion version1;

    void stubMvpProcessInstance() {
        when(engineClient.getProcessInstance(anyString()))
                .thenReturn(Optional.of(new EngineProcessInstance(
                        "pi-1",
                        article.getId().toString(),
                        office.getId().toString(),
                        "mvpArticleCycle:1:abc",
                        ArticleCycleProcess.PROCESS_KEY,
                        false)));
    }

    @BeforeEach
    void seed() throws Exception {
        engineProperties.setEnabled(true);
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = dataManager.create(EditorialOffice.class);
        office.setName("Enqueue handler office");
        office.setSlug("enqueue-" + System.nanoTime());
        office = dataManager.save(office);

        otherOffice = dataManager.create(EditorialOffice.class);
        otherOffice.setName("Other office");
        otherOffice.setSlug("enqueue-other-" + System.nanoTime());
        otherOffice = dataManager.save(otherOffice);

        membership = dataManager.create(Membership.class);
        membership.setUser(admin);
        membership.setOffice(office);
        membership.setRole(MembershipRole.AUTHOR);
        membership = dataManager.save(membership);

        article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Enqueue handler article");
        article.setAuthor(membership);
        article.setSource(ArticleSource.PASTE);
        article.setWorkingDraftDirty(false);
        article = dataManager.save(article);

        version1 = saveVersion(article, 1, loadExampleDocument());
        linkCurrentVersion(version1);
        stubMvpProcessInstance();
    }

    @AfterEach
    void cleanup() {
        jdbcTemplate.update(
                "DELETE FROM scheduled_tasks WHERE task_name = ?",
                com.digitilius.editoriallab.checks.queue.CheckBlockTaskNames.EXECUTE_BLOCK);
        if (article != null) {
            dataManager.load(Article.class).id(article.getId()).optional().ifPresent(loaded -> {
                if (loaded.getCurrentVersion() != null) {
                    loaded.setCurrentVersion(null);
                    dataManager.save(loaded);
                }
            });
        }
        deleteRunsForOffice(office);
        deleteRunsForOffice(otherOffice);
        if (office != null) {
            TestEventCleanup.deleteForOffices(dataManager, List.of(office, otherOffice));
        }
        removeFresh(version1);
        removeFresh(article);
        removeFresh(membership);
        if (office != null) {
            dataManager.load(OfficeSettings.class)
                    .query("select s from editlab_OfficeSettings s where s.office.id = :officeId")
                    .parameter("officeId", office.getId())
                    .list()
                    .forEach(this::removeFresh);
        }
        removeFresh(otherOffice);
        removeFresh(office);
        office = null;
    }

    @Test
    void translationWave1IncludesRequirementsAndOmitsFactsWhenDisabled() throws Exception {
        when(engineClient.getProcessInstance(anyString()))
                .thenReturn(Optional.of(new EngineProcessInstance(
                        "pi-1",
                        article.getId().toString(),
                        office.getId().toString(),
                        "translationCycle:1:abc",
                        TranslationCycleProcess.PROCESS_KEY,
                        false)));
        OfficeSettings settings = dataManager.create(OfficeSettings.class);
        settings.setOffice(office);
        settings.setEnabledChecks("typography,style,glossary,requirements");
        dataManager.save(settings);

        handler.handle(context(TranslationCycleProcess.ELEMENT_ST_WAVE1));

        List<CheckRun> runs = runsForArticle();
        assertThat(runs).hasSize(4);
        assertThat(runs).extracting(CheckRun::getCheckType)
                .containsExactlyInAnyOrder(
                        CheckType.TYPOGRAPHY,
                        CheckType.GLOSSARY,
                        CheckType.STYLE,
                        CheckType.REQUIREMENTS);
        assertThat(runs).extracting(CheckRun::getCheckType).doesNotContain(CheckType.FACTS);
    }

    @Test
    void wave1CreatesMvpTypesOnceEach() throws Exception {
        stubMvpProcessInstance();
        handler.handle(context(ArticleCycleProcess.ELEMENT_ST_WAVE1));

        List<CheckRun> runs = runsForArticle();
        assertThat(runs).hasSize(3);
        assertThat(runs).extracting(CheckRun::getCheckType)
                .containsExactlyInAnyOrder(
                        CheckType.TYPOGRAPHY, CheckType.GLOSSARY, CheckType.STYLE);
        for (CheckRun run : runs) {
            assertThat(run.getWave()).isEqualTo(1);
            assertThat(run.getSelfCheck()).isFalse();
            assertThat(run.getInitiator()).isNull();
        }
    }

    @Test
    void secondHandleIsIdempotent() throws Exception {
        handler.handle(context(ArticleCycleProcess.ELEMENT_ST_WAVE1));
        handler.handle(context(ArticleCycleProcess.ELEMENT_ST_WAVE1));

        assertThat(runsForArticle()).hasSize(3);
    }

    @Test
    void wave2CreatesIndependentSet() throws Exception {
        handler.handle(context(ArticleCycleProcess.ELEMENT_ST_WAVE2));

        List<CheckRun> runs = runsForArticle();
        assertThat(runs).hasSize(2);
        assertThat(runs).extracting(CheckRun::getCheckType)
                .containsExactlyInAnyOrder(CheckType.REQUIREMENTS, CheckType.FACTS);
        assertThat(runs).extracting(CheckRun::getWave).containsOnly(2);
    }

    @Test
    void officeEnabledChecksRestrictWave() throws Exception {
        OfficeSettings settings = dataManager.create(OfficeSettings.class);
        settings.setOffice(office);
        settings.setEnabledChecks("typography");
        dataManager.save(settings);

        handler.handle(context(ArticleCycleProcess.ELEMENT_ST_WAVE1));

        List<CheckRun> runs = runsForArticle();
        assertThat(runs).hasSize(1);
        assertThat(runs.getFirst().getCheckType()).isEqualTo(CheckType.TYPOGRAPHY);
    }

    @Test
    void unknownElementIdIsPermanentFailure() {
        assertThatThrownBy(() -> handler.handle(context("stUnknown")))
                .isInstanceOf(ExternalJobPermanentFailureException.class)
                .hasMessageContaining("Unsupported checks.enqueue elementId");
    }

    @Test
    void missingArticleIsPermanentFailure() {
        UUID missing = UUID.randomUUID();
        assertThatThrownBy(() -> handler.handle(context(ArticleCycleProcess.ELEMENT_ST_WAVE1, missing)))
                .isInstanceOf(ExternalJobPermanentFailureException.class);
    }

    @Test
    void missingCommittedVersionIsPermanentFailure() {
        Article loaded = dataManager.load(Article.class).id(article.getId()).one();
        loaded.setCurrentVersion(null);
        dataManager.save(loaded);

        assertThatThrownBy(() -> handler.handle(context(ArticleCycleProcess.ELEMENT_ST_WAVE1)))
                .isInstanceOf(ExternalJobPermanentFailureException.class)
                .hasMessageContaining("no committed version");
    }

    @Test
    void articleOfficeMismatchIsPermanentFailure() {
        assertThatThrownBy(() -> handler.handle(context(
                        ArticleCycleProcess.ELEMENT_ST_WAVE1, article.getId(), otherOffice.getId())))
                .isInstanceOf(ExternalJobPermanentFailureException.class)
                .hasMessageContaining("does not belong to office");
    }

    @Test
    void missingOfficeTenantIsPermanentFailure() {
        UUID ghostOffice = UUID.randomUUID();
        assertThatThrownBy(() -> handler.handle(context(
                        ArticleCycleProcess.ELEMENT_ST_WAVE1, article.getId(), ghostOffice)))
                .isInstanceOf(ExternalJobPermanentFailureException.class)
                .hasMessageContaining("Office not found");
    }

    @Test
    void dirtyDraftIsTransient() {
        Article loaded = dataManager.load(Article.class).id(article.getId()).one();
        loaded.setWorkingDraftDirty(true);
        dataManager.save(loaded);

        assertThatThrownBy(() -> handler.handle(context(ArticleCycleProcess.ELEMENT_ST_WAVE1)))
                .isInstanceOf(DraftConflictException.class);
    }

    @Test
    void afterCompleteCorrelatesWhenRunsAlreadyDone() {
        when(engineClient.correlateMessage(
                        eq(office.getId().toString()),
                        eq(article.getId().toString()),
                        eq(ArticleCycleProcess.MESSAGE_RUNS_FINISHED),
                        eq(Map.of())))
                .thenReturn(MessageCorrelationResult.DELIVERED);

        CheckRun done = dataManager.create(CheckRun.class);
        done.setArticle(article);
        done.setOffice(office);
        done.setTextVersion(version1);
        done.setCheckType(CheckType.TYPOGRAPHY);
        done.setScope(com.digitilius.editoriallab.entity.RunScope.FULL);
        done.setStatus(CheckRunStatus.DONE);
        done.setWave(1);
        done.setSelfCheck(false);
        dataManager.save(done);

        handler.afterComplete(context(ArticleCycleProcess.ELEMENT_ST_WAVE1));

        verify(engineClient)
                .correlateMessage(
                        office.getId().toString(),
                        article.getId().toString(),
                        ArticleCycleProcess.MESSAGE_RUNS_FINISHED,
                        Map.of());
    }

    @Test
    void afterCompleteCorrelatesOnEmptyWave() {
        when(engineClient.correlateMessage(
                        eq(office.getId().toString()),
                        eq(article.getId().toString()),
                        eq(ArticleCycleProcess.MESSAGE_RUNS_FINISHED),
                        eq(Map.of())))
                .thenReturn(MessageCorrelationResult.DELIVERED);

        handler.afterComplete(context(ArticleCycleProcess.ELEMENT_ST_WAVE1));

        verify(engineClient)
                .correlateMessage(
                        office.getId().toString(),
                        article.getId().toString(),
                        ArticleCycleProcess.MESSAGE_RUNS_FINISHED,
                        Map.of());
    }

    @Test
    void afterCompleteWave2NeverCorrelates() {
        CheckRun done = dataManager.create(CheckRun.class);
        done.setArticle(article);
        done.setOffice(office);
        done.setTextVersion(version1);
        done.setCheckType(CheckType.REQUIREMENTS);
        done.setScope(com.digitilius.editoriallab.entity.RunScope.FULL);
        done.setStatus(CheckRunStatus.DONE);
        done.setWave(2);
        done.setSelfCheck(false);
        dataManager.save(done);

        handler.afterComplete(context(ArticleCycleProcess.ELEMENT_ST_WAVE2));

        verify(engineClient, never())
                .correlateMessage(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void failedRunDoesNotBlockRecreate() throws Exception {
        CheckRun failed = dataManager.create(CheckRun.class);
        failed.setArticle(article);
        failed.setOffice(office);
        failed.setTextVersion(version1);
        failed.setCheckType(CheckType.TYPOGRAPHY);
        failed.setScope(com.digitilius.editoriallab.entity.RunScope.FULL);
        failed.setStatus(CheckRunStatus.FAILED);
        failed.setWave(1);
        failed.setSelfCheck(false);
        dataManager.save(failed);

        handler.handle(context(ArticleCycleProcess.ELEMENT_ST_WAVE1));

        assertThat(runsForArticle().stream().filter(r -> r.getCheckType() == CheckType.TYPOGRAPHY))
                .hasSize(2);
    }

    private ExternalJobContext context(String elementId) {
        return context(elementId, article.getId(), office.getId());
    }

    private ExternalJobContext context(String elementId, UUID articleId) {
        return context(elementId, articleId, office.getId());
    }

    private ExternalJobContext context(String elementId, UUID articleId, UUID tenantOfficeId) {
        EngineExternalJob job = new EngineExternalJob(
                "job-" + System.nanoTime(),
                elementId,
                "pi-1",
                "ex-1",
                tenantOfficeId.toString(),
                3,
                List.of(new EngineExternalJob.RestVariable(
                        "articleId", "string", articleId.toString())));
        return new ExternalJobContextImpl(job, workerProperties);
    }

    private List<CheckRun> runsForArticle() {
        return dataManager.load(CheckRun.class)
                .query("select r from editlab_CheckRun r where r.article.id = :articleId order by r.checkType")
                .parameter("articleId", article.getId())
                .list();
    }

    private void deleteRunsForOffice(EditorialOffice target) {
        if (target == null) {
            return;
        }
        List<CheckRun> runs = dataManager.load(CheckRun.class)
                .query("select r from editlab_CheckRun r where r.office.id = :officeId")
                .parameter("officeId", target.getId())
                .list();
        if (!runs.isEmpty()) {
            dataManager.save(new SaveContext()
                    .removing(runs)
                    .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
        }
    }

    private TextVersion saveVersion(Article target, int number, String documentJson) throws IOException {
        var normalized = documentProcessor.normalize(documentJson);
        TextVersion version = dataManager.create(TextVersion.class);
        version.setArticle(target);
        version.setOffice(office);
        version.setNumber(number);
        version.setDocument(normalized.json());
        version.setPlainText(normalized.plainText());
        version.setHash("d".repeat(64));
        version.setReason(VersionReason.MANUAL);
        version.setCommittedBy(membership);
        return dataManager.save(version);
    }

    private void linkCurrentVersion(TextVersion version) {
        Article loaded = dataManager.load(Article.class).id(article.getId()).one();
        loaded.setCurrentVersion(version);
        dataManager.save(loaded);
    }

    private void removeFresh(Object entity) {
        if (!(entity instanceof BasicEntity basic) || basic.getId() == null) {
            return;
        }
        dataManager.load(entity.getClass()).id(basic.getId()).optional().ifPresent(loaded ->
                dataManager.save(new SaveContext()
                        .removing(loaded)
                        .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
    }

    private String loadExampleDocument() throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/documents/document-example.json")) {
            assertThat(in).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}