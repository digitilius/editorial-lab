// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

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
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.security.UserRepository;
import io.jmix.data.PersistenceHints;
import java.util.List;
import java.util.Map;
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
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class WaveCompletionServiceTest {

    @Autowired
    WaveCompletionService waveCompletionService;

    @Autowired
    EngineProperties engineProperties;

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    @MockitoBean
    EngineClient engineClient;

    EditorialOffice office;
    Article article;
    TextVersion version;
    Membership membership;

    @BeforeEach
    void seed() {
        engineProperties.setEnabled(true);
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = dataManager.create(EditorialOffice.class);
        office.setName("Wave completion office");
        office.setSlug("wave-complete-" + System.nanoTime());
        office = dataManager.save(office);

        membership = dataManager.create(Membership.class);
        membership.setUser(admin);
        membership.setOffice(office);
        membership.setRole(MembershipRole.AUTHOR);
        membership = dataManager.save(membership);

        article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Wave completion article");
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
        version.setHash("e".repeat(64));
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
    void worksWithoutAuthenticatedSecurityContext() {
        SecurityContext previous = SecurityContextHolder.getContext();
        try {
            SecurityContextHolder.clearContext();
            assertThatCode(() -> waveCompletionService.isWaveFinished(article.getId(), 1))
                    .doesNotThrowAnyException();
            assertThatCode(() -> waveCompletionService.hasActiveWaveRuns(article.getId(), version.getId(), 1))
                    .doesNotThrowAnyException();
            assertThatCode(() -> waveCompletionService.notifyIfFinished(article.getId(), 1))
                    .doesNotThrowAnyException();
        } finally {
            SecurityContextHolder.setContext(previous);
        }
    }

    @Test
    void isWaveFinishedWhenAllTerminal() {
        saveRun(CheckType.TYPOGRAPHY, CheckRunStatus.DONE);
        saveRun(CheckType.GLOSSARY, CheckRunStatus.FAILED);

        assertThat(waveCompletionService.isWaveFinished(article.getId(), 1)).isTrue();
    }

    @Test
    void isWaveFinishedFalseWhenRunning() {
        saveRun(CheckType.TYPOGRAPHY, CheckRunStatus.RUNNING);

        assertThat(waveCompletionService.isWaveFinished(article.getId(), 1)).isFalse();
    }

    @Test
    void isWaveFinishedTrueWhenNoRuns() {
        assertThat(waveCompletionService.isWaveFinished(article.getId(), 1)).isTrue();
    }

    @Test
    void notifyCorrelatesWhenFinished() {
        when(engineClient.correlateMessage(
                        eq(office.getId().toString()),
                        eq(article.getId().toString()),
                        eq(ArticleCycleProcess.MESSAGE_RUNS_FINISHED),
                        eq(Map.of())))
                .thenReturn(MessageCorrelationResult.DELIVERED);

        assertThatCode(() -> waveCompletionService.notifyIfFinished(article.getId(), 1))
                .doesNotThrowAnyException();
        verify(engineClient)
                .correlateMessage(
                        office.getId().toString(),
                        article.getId().toString(),
                        ArticleCycleProcess.MESSAGE_RUNS_FINISHED,
                        Map.of());
    }

    @Test
    void notifySkipsCorrelateWhenNotFinished() {
        saveRun(CheckType.TYPOGRAPHY, CheckRunStatus.QUEUED);

        waveCompletionService.notifyIfFinished(article.getId(), 1);

        verify(engineClient, never()).correlateMessage(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void notifyNoThrowOnNoWaitingExecution() {
        when(engineClient.correlateMessage(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(MessageCorrelationResult.NO_WAITING_EXECUTION);

        assertThatCode(() -> waveCompletionService.notifyIfFinished(article.getId(), 1))
                .doesNotThrowAnyException();
    }

    @Test
    void notifySwallowsEngineUnavailable() {
        when(engineClient.correlateMessage(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenThrow(new EngineUnavailableException("down", new RuntimeException("down")));

        assertThatCode(() -> waveCompletionService.notifyIfFinished(article.getId(), 1))
                .doesNotThrowAnyException();
    }

    @Test
    void wave2NeverCorrelates() {
        saveRun(CheckType.REQUIREMENTS, CheckRunStatus.DONE, 2);

        waveCompletionService.notifyIfFinished(article.getId(), 2);

        verify(engineClient, never()).correlateMessage(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void notifyNoOpWhenEngineDisabled() {
        engineProperties.setEnabled(false);

        waveCompletionService.notifyIfFinished(article.getId(), 1);

        verify(engineClient, never()).correlateMessage(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    private void saveRun(CheckType type, CheckRunStatus status) {
        saveRun(type, status, 1);
    }

    private void saveRun(CheckType type, CheckRunStatus status, int wave) {
        CheckRun run = dataManager.create(CheckRun.class);
        run.setArticle(article);
        run.setOffice(office);
        run.setTextVersion(version);
        run.setCheckType(type);
        run.setScope(RunScope.FULL);
        run.setStatus(status);
        run.setWave(wave);
        run.setSelfCheck(false);
        dataManager.save(run);
    }

    private void deleteRuns() {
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