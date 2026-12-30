// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.api.service.ArticlesApiService;
import com.digitilius.editoriallab.conversion.MarkdownPasteConverter;
import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.CheckRunsTestSupport;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.security.SystemAuthenticator;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
@TestPropertySource(
        properties = {
            "db-scheduler.enabled=true",
            "db-scheduler.polling-interval=PT1H",
            "db-scheduler.threads=1"
        })
class OnboardingDemoChecksServiceTest {

    @Autowired
    DataManager dataManager;

    @Autowired
    OnboardingDemoChecksService onboardingDemoChecksService;

    @Autowired
    VersionService versionService;

    @Autowired
    MarkdownPasteConverter markdownPasteConverter;

    @Autowired
    DocumentProcessor documentProcessor;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    PlatformTransactionManager transactionManager;

    @Autowired
    SystemAuthenticator systemAuthenticator;

    @Autowired
    ArticlesApiService articlesApiService;

    @Autowired
    JmixMembershipRoleAssignments membershipRoleAssignments;

    final List<EditorialOffice> offices = new ArrayList<>();
    final List<Membership> memberships = new ArrayList<>();
    final List<User> users = new ArrayList<>();
    final List<RoleAssignmentEntity> roleAssignments = new ArrayList<>();

    @AfterEach
    void tearDown() {
        CheckRunsTestSupport.deleteAllCheckBlockScheduledTasks(jdbcTemplate);
        for (RoleAssignmentEntity assignment : roleAssignments) {
            if (assignment.getUsername() != null) {
                jdbcTemplate.update(
                        "delete from SEC_ROLE_ASSIGNMENT where USERNAME = ? and ROLE_CODE = ?",
                        assignment.getUsername(),
                        assignment.getRoleCode());
            }
        }
        roleAssignments.clear();
        for (EditorialOffice office : offices) {
            UUID officeId = office.getId();
            jdbcTemplate.update("update EDITLAB_EDITORIAL_OFFICE set DEMO_ARTICLE_ID = null where ID = ?", officeId);
            jdbcTemplate.update("update EDITLAB_ARTICLE set CURRENT_VERSION_ID = null where OFFICE_ID = ?", officeId);
            jdbcTemplate.update("update EDITLAB_USER set DEFAULT_OFFICE_ID = null where DEFAULT_OFFICE_ID = ?", officeId);
            jdbcTemplate.update("delete from EDITLAB_CHECK_RUN where OFFICE_ID = ?", officeId);
            jdbcTemplate.update("delete from EDITLAB_TEXT_VERSION where OFFICE_ID = ?", officeId);
            jdbcTemplate.update("delete from EDITLAB_EVENT where OFFICE_ID = ?", officeId);
            jdbcTemplate.update("delete from EDITLAB_ARTICLE where OFFICE_ID = ?", officeId);
            jdbcTemplate.update("delete from EDITLAB_OFFICE_SETTINGS where OFFICE_ID = ?", officeId);
            jdbcTemplate.update("delete from EDITLAB_MEMBERSHIP where OFFICE_ID = ?", officeId);
            jdbcTemplate.update("delete from EDITLAB_EDITORIAL_OFFICE where ID = ?", officeId);
        }
        for (User u : users) {
            jdbcTemplate.update("delete from EDITLAB_USER where ID = ?", u.getId());
        }
        memberships.clear();
        users.clear();
        offices.clear();
    }

    @Test
    void enqueuesChecksOnceForDemoArticle() {
        EditorialOffice office = createOffice("Demo office", "demo-chk-" + System.nanoTime());
        Membership membership = createEditor(office);
        Article article = createArticle(office, membership, "Demo");
        versionService.commitFirstVersionAsHuman(article.getId(), membership.getId());

        office.setDemoArticle(article);
        dataManager.save(office);

        onboardingDemoChecksService.ensureDemoArticleChecks(article.getId(), membership.getId());
        Long countAfterFirst = dataManager.loadValue(
                        "select count(r) from editlab_CheckRun r where r.article.id = :articleId",
                        Long.class)
                .parameter("articleId", article.getId())
                .one();
        assertThat(countAfterFirst).isEqualTo(2L);

        onboardingDemoChecksService.ensureDemoArticleChecks(article.getId(), membership.getId());
        Long countAfterSecond = dataManager.loadValue(
                        "select count(r) from editlab_CheckRun r where r.article.id = :articleId",
                        Long.class)
                .parameter("articleId", article.getId())
                .one();
        assertThat(countAfterSecond).isEqualTo(countAfterFirst);
    }

    @Test
    void skipsNonDemoArticle() {
        EditorialOffice office = createOffice("Other", "other-chk-" + System.nanoTime());
        Membership membership = createEditor(office);
        Article article = createArticle(office, membership, "Regular");

        onboardingDemoChecksService.ensureDemoArticleChecks(article.getId(), membership.getId());

        Long count = dataManager.loadValue(
                        "select count(r) from editlab_CheckRun r where r.article.id = :articleId",
                        Long.class)
                .parameter("articleId", article.getId())
                .one();
        assertThat(count).isZero();
    }

    @Test
    void ensureDemoArticleChecksFromAfterCommit_enqueuesInSeparateTransaction() {
        DemoArticleFixture fixture = prepareDemoArticleFixture();

        TransactionTemplate outer = new TransactionTemplate(transactionManager);
        outer.executeWithoutResult(status -> TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        systemAuthenticator.withSystem(() -> {
                            onboardingDemoChecksService.ensureDemoArticleChecks(
                                    fixture.articleId(), fixture.membershipId());
                            return null;
                        });
                    }
                }));

        assertDemoArticleHasTwoRunsWithScheduledJobs(fixture.articleId());

        onboardingDemoChecksService.ensureDemoArticleChecks(fixture.articleId(), fixture.membershipId());
        assertRunCount(fixture.articleId(), 2L);
    }

    @Test
    void ensureDemoArticleChecksFromAfterCommit_skippedWhenOuterTransactionRollsBack() {
        DemoArticleFixture fixture = prepareDemoArticleFixture();

        TransactionTemplate outer = new TransactionTemplate(transactionManager);
        outer.executeWithoutResult(status -> {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    systemAuthenticator.withSystem(() -> {
                        onboardingDemoChecksService.ensureDemoArticleChecks(
                                fixture.articleId(), fixture.membershipId());
                        return null;
                    });
                }
            });
            status.setRollbackOnly();
        });

        assertRunCount(fixture.articleId(), 0L);
    }

    @Test
    void getArticle_enqueuesDemoChecksWhenRunsMissing() {
        DemoArticleFixture fixture = prepareDemoArticleFixture();
        User user = dataManager.load(User.class).id(fixture.userId()).one();
        grantEditorRoles(user);

        systemAuthenticator.withUser(user.getUsername(), () -> {
            articlesApiService.getArticle(user.getId(), fixture.articleId());
            return null;
        });
        assertDemoArticleHasTwoRunsWithScheduledJobs(fixture.articleId());

        systemAuthenticator.withUser(user.getUsername(), () -> {
            articlesApiService.getArticle(user.getId(), fixture.articleId());
            return null;
        });
        assertRunCount(fixture.articleId(), 2L);
    }

    private DemoArticleFixture prepareDemoArticleFixture() {
        EditorialOffice office = createOffice("Demo office", "demo-after-commit-" + System.nanoTime());
        Membership membership = createEditor(office);
        Article article = createArticle(office, membership, "Demo");
        versionService.commitFirstVersionAsHuman(article.getId(), membership.getId());
        office.setDemoArticle(article);
        dataManager.save(office);
        return new DemoArticleFixture(article.getId(), membership.getId(), membership.getUser().getId());
    }

    private void assertRunCount(UUID articleId, long expected) {
        Long count = dataManager.loadValue(
                        "select count(r) from editlab_CheckRun r where r.article.id = :articleId",
                        Long.class)
                .parameter("articleId", articleId)
                .one();
        assertThat(count).isEqualTo(expected);
    }

    private void assertDemoArticleHasTwoRunsWithScheduledJobs(UUID articleId) {
        List<CheckRun> runs = dataManager.load(CheckRun.class)
                .query("select r from editlab_CheckRun r where r.article.id = :articleId order by r.checkType")
                .parameter("articleId", articleId)
                .list();
        assertThat(runs).hasSize(2);
        for (CheckRun run : runs) {
            assertThat(CheckRunsTestSupport.taskInstancesForRun(jdbcTemplate, run.getId())).isNotEmpty();
        }
    }

    private void grantEditorRoles(User user) {
        SaveContext saveContext = new SaveContext();
        membershipRoleAssignments
                .assignmentsFor(user.getUsername(), MembershipRole.EDITOR)
                .forEach(entity -> {
                    saveContext.saving(entity);
                    roleAssignments.add(entity);
                });
        dataManager.save(saveContext);
    }

    private record DemoArticleFixture(UUID articleId, UUID membershipId, UUID userId) {}

    private EditorialOffice createOffice(String name, String slug) {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName(name);
        office.setSlug(slug);
        office = dataManager.save(office);
        offices.add(office);
        return office;
    }

    private Membership createEditor(EditorialOffice office) {
        User user = dataManager.create(User.class);
        user.setUsername("demo-user-" + System.nanoTime());
        user.setPassword("{noop}secret");
        user = dataManager.save(user);
        users.add(user);

        Membership membership = dataManager.create(Membership.class);
        membership.setUser(user);
        membership.setOffice(office);
        membership.setRole(MembershipRole.EDITOR);
        membership.setActive(true);
        membership = dataManager.save(membership);
        memberships.add(membership);
        return membership;
    }

    private Article createArticle(EditorialOffice office, Membership author, String title) {
        String rawJson = markdownPasteConverter.toDocumentJson("Пример текста для проверки.");
        String normalized = documentProcessor.normalize(rawJson).json();
        Article article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle(title);
        article.setState(ArticleState.DRAFT);
        article.setAuthor(author);
        article.setCurrentAssignee(author);
        article.setSource(ArticleSource.PASTE);
        article.setWorkingDraft(normalized);
        article.setWorkingDraftDirty(false);
        article.setDraftRevision(0);
        return dataManager.save(article);
    }
}
