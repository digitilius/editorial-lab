// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.conversion.MarkdownPasteConverter;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.UUID;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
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

    final List<EditorialOffice> offices = new ArrayList<>();
    final List<Membership> memberships = new ArrayList<>();
    final List<User> users = new ArrayList<>();

    @AfterEach
    void tearDown() {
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
