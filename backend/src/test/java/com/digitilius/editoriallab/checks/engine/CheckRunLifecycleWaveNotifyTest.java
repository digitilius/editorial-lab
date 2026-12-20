// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.engine;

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
import com.digitilius.editoriallab.process.WaveCompletionService;
import com.digitilius.editoriallab.service.EventLog;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.security.UserRepository;
import io.jmix.data.PersistenceHints;
import java.util.List;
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

import static org.mockito.Mockito.verify;

@SpringBootTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CheckRunLifecycleWaveNotifyTest {

    @Autowired
    CheckRunLifecycle lifecycle;

    @Autowired
    EventLog eventLog;

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    @MockitoBean
    WaveCompletionService waveCompletionService;

    EditorialOffice office;
    Article article;
    TextVersion version;
    Membership membership;

    @BeforeEach
    void seed() {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = dataManager.create(EditorialOffice.class);
        office.setName("Lifecycle notify office");
        office.setSlug("lc-notify-" + System.nanoTime());
        office = dataManager.save(office);

        membership = dataManager.create(Membership.class);
        membership.setUser(admin);
        membership.setOffice(office);
        membership.setRole(MembershipRole.AUTHOR);
        membership = dataManager.save(membership);

        article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Lifecycle notify article");
        article.setAuthor(membership);
        article.setSource(ArticleSource.PASTE);
        article.setWorkingDraftDirty(false);
        article = dataManager.save(article);

        version = dataManager.create(TextVersion.class);
        version.setArticle(article);
        version.setOffice(office);
        version.setNumber(1);
        version.setDocument("{}");
        version.setPlainText("text");
        version.setHash("a".repeat(64));
        version.setReason(VersionReason.MANUAL);
        version.setCommittedBy(membership);
        version = dataManager.save(version);

        Article loaded = dataManager.load(Article.class).id(article.getId()).one();
        loaded.setCurrentVersion(version);
        article = dataManager.save(loaded);
    }

    @AfterEach
    void cleanup() {
        if (office != null) {
            TestEventCleanup.deleteForOffices(dataManager, List.of(office));
        }
        deleteRuns();
        if (article != null) {
            dataManager.load(Article.class).id(article.getId()).optional().ifPresent(loaded -> {
                loaded.setCurrentVersion(null);
                dataManager.save(loaded);
            });
        }
        removeFresh(version);
        removeFresh(article);
        removeFresh(membership);
        removeFresh(office);
        office = null;
    }

    @Test
    void markRunFailedSchedulesWaveNotify() {
        CheckRun run = saveRun(CheckRunStatus.QUEUED);

        lifecycle.markRunFailed(run.getId(), "failed", eventLog);

        verify(waveCompletionService).scheduleNotifyIfFinishedAfterCommit(article.getId(), 1);
    }

    @Test
    void manualRunSkipsNotify() {
        CheckRun run = dataManager.create(CheckRun.class);
        run.setArticle(article);
        run.setOffice(office);
        run.setTextVersion(version);
        run.setCheckType(CheckType.TYPOGRAPHY);
        run.setScope(RunScope.FULL);
        run.setStatus(CheckRunStatus.QUEUED);
        run.setWave(null);
        run.setSelfCheck(true);
        run = dataManager.save(run);

        lifecycle.markRunFailed(run.getId(), "failed", eventLog);

        org.mockito.Mockito.verifyNoInteractions(waveCompletionService);
    }

    private CheckRun saveRun(CheckRunStatus status) {
        CheckRun run = dataManager.create(CheckRun.class);
        run.setArticle(article);
        run.setOffice(office);
        run.setTextVersion(version);
        run.setCheckType(CheckType.TYPOGRAPHY);
        run.setScope(RunScope.FULL);
        run.setStatus(status);
        run.setWave(1);
        run.setSelfCheck(false);
        return dataManager.save(run);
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