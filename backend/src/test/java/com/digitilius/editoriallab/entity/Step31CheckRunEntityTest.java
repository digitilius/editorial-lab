// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;

import java.time.OffsetDateTime;
import java.util.List;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.security.UserRepository;
import io.jmix.data.PersistenceHints;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
public class Step31CheckRunEntityTest {

    private static final String SAMPLE_DOCUMENT = "{\"schemaVersion\":1}";
    private static final String SAMPLE_HASH = "a".repeat(64);

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    EditorialOffice office;
    Membership membership;
    Article article;
    TextVersion textVersion;
    CheckRun runWithInitiator;
    CheckRun runWithoutInitiator;

    @Test
    void savesAndLoadsCheckRuns() {
        User admin = (User) userRepository.loadUserByUsername("admin");

        office = dataManager.create(EditorialOffice.class);
        office.setName("Check run test office");
        office.setSlug("check-run-test-" + System.nanoTime());
        office = dataManager.save(office);

        membership = dataManager.create(Membership.class);
        membership.setUser(admin);
        membership.setOffice(office);
        membership.setRole(MembershipRole.AUTHOR);
        membership = dataManager.save(membership);

        article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Test article");
        article.setAuthor(membership);
        article.setSource(ArticleSource.PASTE);
        article = dataManager.save(article);

        textVersion = dataManager.create(TextVersion.class);
        textVersion.setArticle(article);
        textVersion.setOffice(office);
        textVersion.setNumber(1);
        textVersion.setDocument(SAMPLE_DOCUMENT);
        textVersion.setPlainText("plain");
        textVersion.setHash(SAMPLE_HASH);
        textVersion.setReason(VersionReason.MANUAL);
        textVersion.setCommittedBy(membership);
        textVersion = dataManager.save(textVersion);

        OffsetDateTime startedAt = OffsetDateTime.parse("2026-01-15T10:00:00+03:00");
        String blockIdsJson = "[\"b1\",\"b2\"]";
        String reportJson = "{\"items\":1}";

        runWithInitiator = dataManager.create(CheckRun.class);
        runWithInitiator.setArticle(article);
        runWithInitiator.setOffice(article.getOffice());
        runWithInitiator.setTextVersion(textVersion);
        runWithInitiator.setCheckType(CheckType.TYPOGRAPHY);
        runWithInitiator.setScope(RunScope.CHANGED_BLOCKS);
        runWithInitiator.setBlockIds(blockIdsJson);
        runWithInitiator.setInitiator(membership);
        runWithInitiator.setSelfCheck(true);
        runWithInitiator.setStatus(CheckRunStatus.RUNNING);
        runWithInitiator.setStartedAt(startedAt);
        runWithInitiator.setReport(reportJson);
        runWithInitiator = dataManager.save(runWithInitiator);

        runWithoutInitiator = dataManager.create(CheckRun.class);
        runWithoutInitiator.setArticle(article);
        runWithoutInitiator.setOffice(article.getOffice());
        runWithoutInitiator.setTextVersion(textVersion);
        runWithoutInitiator.setCheckType(CheckType.STYLE);
        runWithoutInitiator.setScope(RunScope.FULL);
        runWithoutInitiator.setStatus(CheckRunStatus.QUEUED);
        runWithoutInitiator = dataManager.save(runWithoutInitiator);

        CheckRun loadedWithInitiator =
                dataManager.load(CheckRun.class).id(runWithInitiator.getId()).one();
        CheckRun loadedWithoutInitiator =
                dataManager.load(CheckRun.class).id(runWithoutInitiator.getId()).one();

        assertThat(loadedWithInitiator.getOffice().getId()).isEqualTo(article.getOffice().getId());
        assertThat(loadedWithInitiator.getCheckType()).isEqualTo(CheckType.TYPOGRAPHY);
        assertThat(loadedWithInitiator.getScope()).isEqualTo(RunScope.CHANGED_BLOCKS);
        assertThat(loadedWithInitiator.getBlockIds()).isEqualTo(blockIdsJson);
        assertThat(loadedWithInitiator.getInitiator().getId()).isEqualTo(membership.getId());
        assertThat(loadedWithInitiator.getSelfCheck()).isTrue();
        assertThat(loadedWithInitiator.getStatus()).isEqualTo(CheckRunStatus.RUNNING);
        assertThat(loadedWithInitiator.getStartedAt()).isEqualTo(startedAt);
        assertThat(loadedWithInitiator.getReport()).isEqualTo(reportJson);
        assertThat(loadedWithInitiator.getTextVersion().getId()).isEqualTo(textVersion.getId());

        assertThat(loadedWithoutInitiator.getInitiator()).isNull();
        assertThat(loadedWithoutInitiator.getScope()).isEqualTo(RunScope.FULL);
        assertThat(loadedWithoutInitiator.getStatus()).isEqualTo(CheckRunStatus.QUEUED);

        assertThat(RunScope.fromId("changed_blocks")).isEqualTo(RunScope.CHANGED_BLOCKS);
        assertThat(CheckRunStatus.fromId(50)).isEqualTo(CheckRunStatus.OUTDATED);
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.deleteForOffices(dataManager, List.of(office));
        removeFresh(runWithoutInitiator);
        removeFresh(runWithInitiator);
        removeFresh(textVersion);
        if (article != null) {
            dataManager.load(Article.class).id(article.getId()).optional().ifPresent(reloaded -> {
                if (reloaded.getCurrentVersion() != null) {
                    reloaded.setCurrentVersion(null);
                    dataManager.save(reloaded);
                }
            });
        }
        removeFresh(article);
        removeFresh(membership);
        removeFresh(office);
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