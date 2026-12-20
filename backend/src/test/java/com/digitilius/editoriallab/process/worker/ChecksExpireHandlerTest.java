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
import com.digitilius.editoriallab.entity.RunScope;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.VersionReason;
import com.digitilius.editoriallab.process.ArticleCycleProcess;
import com.digitilius.editoriallab.process.EngineExternalJob;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.security.UserRepository;
import io.jmix.data.PersistenceHints;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ChecksExpireHandlerTest {

    @Autowired
    ChecksExpireHandler handler;

    @Autowired
    EngineWorkerProperties workerProperties;

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    EditorialOffice office;
    EditorialOffice otherOffice;
    Membership membership;
    Article article;
    TextVersion version1;

    @BeforeEach
    void seed() {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = dataManager.create(EditorialOffice.class);
        office.setName("Expire handler office");
        office.setSlug("expire-" + System.nanoTime());
        office = dataManager.save(office);

        otherOffice = dataManager.create(EditorialOffice.class);
        otherOffice.setName("Expire other office");
        otherOffice.setSlug("expire-other-" + System.nanoTime());
        otherOffice = dataManager.save(otherOffice);

        membership = dataManager.create(Membership.class);
        membership.setUser(admin);
        membership.setOffice(office);
        membership.setRole(MembershipRole.AUTHOR);
        membership = dataManager.save(membership);

        article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Expire handler article");
        article.setAuthor(membership);
        article.setSource(ArticleSource.PASTE);
        article.setWorkingDraftDirty(false);
        article = dataManager.save(article);

        version1 = dataManager.create(TextVersion.class);
        version1.setArticle(article);
        version1.setOffice(office);
        version1.setNumber(1);
        version1.setDocument("{}");
        version1.setPlainText("text");
        version1.setHash("f".repeat(64));
        version1.setReason(VersionReason.MANUAL);
        version1.setCommittedBy(membership);
        version1 = dataManager.save(version1);

        Article loaded = dataManager.load(Article.class).id(article.getId()).one();
        loaded.setCurrentVersion(version1);
        dataManager.save(loaded);
    }

    @AfterEach
    void cleanup() {
        if (office != null) {
            TestEventCleanup.deleteForOffices(dataManager, List.of(office, otherOffice));
        }
        deleteRuns();
        if (article != null) {
            dataManager.load(Article.class).id(article.getId()).optional().ifPresent(loaded -> {
                loaded.setCurrentVersion(null);
                dataManager.save(loaded);
            });
        }
        removeFresh(version1);
        removeFresh(article);
        removeFresh(membership);
        removeFresh(otherOffice);
        removeFresh(office);
        office = null;
    }

    @Test
    void failsQueuedAndRunningOnly() throws Exception {
        CheckRun queued = saveRun(CheckType.TYPOGRAPHY, CheckRunStatus.QUEUED);
        CheckRun running = saveRun(CheckType.GLOSSARY, CheckRunStatus.RUNNING);
        CheckRun done = saveRun(CheckType.STYLE, CheckRunStatus.DONE);

        handler.handle(context(ArticleCycleProcess.ELEMENT_ST_EXPIRE1));

        assertThat(reload(queued).getStatus()).isEqualTo(CheckRunStatus.FAILED);
        assertThat(reload(queued).getError()).isEqualTo(ChecksExpireHandler.EXPIRE_MESSAGE);
        assertThat(reload(running).getStatus()).isEqualTo(CheckRunStatus.FAILED);
        assertThat(reload(done).getStatus()).isEqualTo(CheckRunStatus.DONE);
    }

    @Test
    void secondHandleIsIdempotent() throws Exception {
        CheckRun queued = saveRun(CheckType.TYPOGRAPHY, CheckRunStatus.QUEUED);
        handler.handle(context(ArticleCycleProcess.ELEMENT_ST_EXPIRE1));
        handler.handle(context(ArticleCycleProcess.ELEMENT_ST_EXPIRE1));

        assertThat(reload(queued).getStatus()).isEqualTo(CheckRunStatus.FAILED);
    }

    @Test
    void wrongElementIdIsPermanentFailure() {
        assertThatThrownBy(() -> handler.handle(context("stUnknown")))
                .isInstanceOf(ExternalJobPermanentFailureException.class)
                .hasMessageContaining("Unsupported checks.expire elementId");
    }

    @Test
    void missingCommittedVersionReturnsEmpty() throws Exception {
        Article loaded = dataManager.load(Article.class).id(article.getId()).one();
        loaded.setCurrentVersion(null);
        dataManager.save(loaded);
        saveRun(CheckType.TYPOGRAPHY, CheckRunStatus.QUEUED);

        assertThat(handler.handle(context(ArticleCycleProcess.ELEMENT_ST_EXPIRE1)))
                .isEqualTo(ExternalJobResult.EMPTY);
    }

    @Test
    void noActiveRunsReturnsEmpty() throws Exception {
        saveRun(CheckType.TYPOGRAPHY, CheckRunStatus.DONE);

        assertThat(handler.handle(context(ArticleCycleProcess.ELEMENT_ST_EXPIRE1)))
                .isEqualTo(ExternalJobResult.EMPTY);
    }

    @Test
    void articleOfficeMismatchIsPermanentFailure() {
        assertThatThrownBy(() -> handler.handle(context(article.getId(), otherOffice.getId())))
                .isInstanceOf(ExternalJobPermanentFailureException.class)
                .hasMessageContaining("does not belong to office");
    }

    private CheckRun reload(CheckRun run) {
        return dataManager.load(CheckRun.class).id(run.getId()).one();
    }

    private CheckRun saveRun(CheckType type, CheckRunStatus status) {
        CheckRun run = dataManager.create(CheckRun.class);
        run.setArticle(article);
        run.setOffice(office);
        run.setTextVersion(version1);
        run.setCheckType(type);
        run.setScope(RunScope.FULL);
        run.setStatus(status);
        run.setWave(1);
        run.setSelfCheck(false);
        return dataManager.save(run);
    }

    private ExternalJobContext context(String elementId) {
        return context(article.getId(), office.getId(), elementId);
    }

    private ExternalJobContext context(UUID articleId, UUID tenantOfficeId) {
        return context(articleId, tenantOfficeId, ArticleCycleProcess.ELEMENT_ST_EXPIRE1);
    }

    private ExternalJobContext context(UUID articleId, UUID tenantOfficeId, String elementId) {
        EngineExternalJob job = new EngineExternalJob(
                "job-expire-" + System.nanoTime(),
                elementId,
                "pi-1",
                "ex-1",
                tenantOfficeId.toString(),
                3,
                List.of(new EngineExternalJob.RestVariable(
                        "articleId", "string", articleId.toString())));
        return new ExternalJobContextImpl(job, workerProperties);
    }

    private void deleteRuns() {
        if (article == null) {
            return;
        }
        List<CheckRun> runs = dataManager.load(CheckRun.class)
                .query("select r from editlab_CheckRun r where r.article.id = :articleId")
                .parameter("articleId", article.getId())
                .list();
        if (!runs.isEmpty()) {
            dataManager.save(new SaveContext()
                    .removing(runs)
                    .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
        }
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
}