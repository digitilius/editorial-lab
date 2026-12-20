// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.guard;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.BasicEntity;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckRunStatus;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingStatus;
import com.digitilius.editoriallab.entity.FindingType;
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

@SpringBootTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class FindingGuardTest {

    @Autowired
    FindingGuard findingGuard;

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    EditorialOffice office;
    Article article;
    TextVersion version;
    Membership membership;

    @BeforeEach
    void seed() {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = dataManager.create(EditorialOffice.class);
        office.setName("Guard office");
        office.setSlug("guard-" + System.nanoTime());
        office = dataManager.save(office);

        membership = dataManager.create(Membership.class);
        membership.setUser(admin);
        membership.setOffice(office);
        membership.setRole(MembershipRole.AUTHOR);
        membership = dataManager.save(membership);

        article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Guard article");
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
        version.setHash("f".repeat(64));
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
        deleteFindingsAndRuns();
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
    void emptyWhenNoCurrentVersion() {
        Article loaded = dataManager.load(Article.class).id(article.getId()).one();
        loaded.setCurrentVersion(null);
        dataManager.save(loaded);

        GuardResult result = findingGuard.evaluate(article.getId(), GuardedTransition.CLOSE_MEANING);
        assertThat(result.blockers()).isEmpty();
        assertThat(result.overridable()).isFalse();
    }

    @Test
    void outdatedFindingDoesNotBlock() {
        saveFinding(FindingType.REQUIREMENT, FindingSeverity.MANDATORY, FindingStatus.OUTDATED, "old");

        GuardResult result = findingGuard.evaluate(article.getId(), GuardedTransition.CLOSE_MEANING);
        assertThat(result.blockers()).isEmpty();
    }

    @Test
    void closeMeaningMandatoryRequirementBlocksWithOverride() {
        Finding finding = saveFinding(
                FindingType.REQUIREMENT, FindingSeverity.MANDATORY, FindingStatus.OPEN, "Нужна правка");

        GuardResult result = findingGuard.evaluate(article.getId(), GuardedTransition.CLOSE_MEANING);
        assertThat(result.overridable()).isTrue();
        assertThat(result.blockers()).hasSize(1);
        Blocker blocker = result.blockers().getFirst();
        assertThat(blocker.kind()).isEqualTo(BlockerKind.FINDING);
        assertThat(blocker.id()).isEqualTo(finding.getId());
        assertThat(blocker.title()).startsWith("Требование:");
    }

    @Test
    void closeMeaningWaveRunningBlocks() {
        saveRun(CheckType.TYPOGRAPHY, CheckRunStatus.RUNNING, 1);

        GuardResult result = findingGuard.evaluate(article.getId(), GuardedTransition.CLOSE_MEANING);
        assertThat(result.blockers())
                .anyMatch(b -> b.kind() == BlockerKind.OTHER && b.id() == null && b.title().contains("Волна 1"));
    }

    @Test
    void closeMeaningZeroWaveRunsDoNotBlock() {
        GuardResult result = findingGuard.evaluate(article.getId(), GuardedTransition.CLOSE_MEANING);
        assertThat(result.blockers()).isEmpty();
    }

    @Test
    void closeMeaningWaveAllDoneDoesNotBlockWave() {
        saveRun(CheckType.TYPOGRAPHY, CheckRunStatus.DONE, 1);

        GuardResult result = findingGuard.evaluate(article.getId(), GuardedTransition.CLOSE_MEANING);
        assertThat(result.blockers()).noneMatch(b -> b.kind() == BlockerKind.OTHER);
    }

    @Test
    void readyFindingAndFailedRunProduceTwoBlockers() {
        saveFinding(FindingType.GAP, FindingSeverity.MANDATORY, FindingStatus.OPEN, "gap");
        saveRun(CheckType.REQUIREMENTS, CheckRunStatus.FAILED, 2);

        GuardResult result = findingGuard.evaluate(article.getId(), GuardedTransition.READY);
        assertThat(result.blockers()).hasSize(2);
        assertThat(result.blockers().stream().map(Blocker::kind))
                .containsExactlyInAnyOrder(BlockerKind.FINDING, BlockerKind.RUN);
    }

    @Test
    void readyWaveTwoZeroRunsDoNotBlock() {
        GuardResult result = findingGuard.evaluate(article.getId(), GuardedTransition.READY);
        assertThat(result.blockers()).isEmpty();
    }

    @Test
    void readyWhenClean() {
        saveRun(CheckType.FACTS, CheckRunStatus.DONE, 2);

        GuardResult result = findingGuard.evaluate(article.getId(), GuardedTransition.READY);
        assertThat(result.blockers()).isEmpty();
        assertThat(result.overridable()).isFalse();
    }

    @Test
    void publishAlwaysEmpty() {
        saveFinding(FindingType.REQUIREMENT, FindingSeverity.MANDATORY, FindingStatus.OPEN, "x");
        saveRun(CheckType.TYPOGRAPHY, CheckRunStatus.FAILED, 1);

        GuardResult result = findingGuard.evaluate(article.getId(), GuardedTransition.PUBLISH);
        assertThat(result).isEqualTo(GuardResult.empty());
    }

    private Finding saveFinding(
            FindingType type, FindingSeverity severity, FindingStatus status, String title) {
        Finding finding = dataManager.create(Finding.class);
        finding.setArticle(article);
        finding.setOffice(office);
        finding.setType(type);
        finding.setSeverity(severity);
        finding.setStatus(status);
        finding.setTitle(title);
        finding.setAutoFix(false);
        finding.setPlaceNotFound(false);
        finding.setNeedsRecheck(false);
        return dataManager.save(finding);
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

    private void deleteFindingsAndRuns() {
        if (article == null) {
            return;
        }
        List<Finding> findings = dataManager.load(Finding.class)
                .query("select f from editlab_Finding f where f.article.id = :articleId")
                .parameter("articleId", article.getId())
                .list();
        List<CheckRun> runs = dataManager.load(CheckRun.class)
                .query("select r from editlab_CheckRun r where r.article.id = :articleId")
                .parameter("articleId", article.getId())
                .list();
        SaveContext ctx = new SaveContext().setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true);
        if (!findings.isEmpty()) {
            ctx.removing(findings);
        }
        if (!runs.isEmpty()) {
            ctx.removing(runs);
        }
        if (!findings.isEmpty() || !runs.isEmpty()) {
            dataManager.save(ctx);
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