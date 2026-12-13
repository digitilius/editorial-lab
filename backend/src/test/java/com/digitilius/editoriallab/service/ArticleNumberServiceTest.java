// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.repository.ArticleRepository;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.validation.CustomValidationException;
import io.jmix.core.security.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Integration tests for {@link ArticleNumberService}: per-office sequence assignment and immutability.
 */
@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
public class ArticleNumberServiceTest {

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    @Autowired
    ArticleRepository articleRepository;

    @Autowired
    ArticleNumberService articleNumberService;

    final List<Article> articles = new ArrayList<>();
    final List<Membership> memberships = new ArrayList<>();
    final List<EditorialOffice> offices = new ArrayList<>();

    @Test
    void assignsConsecutiveNumbersWithinOffice() {
        EditorialOffice office = createOffice();
        Membership author = createAuthor(office);

        Article first = saveArticle(office, author);
        Article second = saveArticle(office, author);
        Article third = saveArticle(office, author);

        assertThat(first.getNumber()).isEqualTo(1L);
        assertThat(second.getNumber()).isEqualTo(2L);
        assertThat(third.getNumber()).isEqualTo(3L);
    }

    @Test
    void startsNumberingAtOneInEachOffice() {
        EditorialOffice officeA = createOffice();
        EditorialOffice officeB = createOffice();
        Membership authorA = createAuthor(officeA);
        Membership authorB = createAuthor(officeB);

        Article inA = saveArticle(officeA, authorA);
        Article inB = saveArticle(officeB, authorB);

        assertThat(inA.getNumber()).isEqualTo(1L);
        assertThat(inB.getNumber()).isEqualTo(1L);
        assertThat(articleNumberService.sequenceNameForOffice(officeA.getId()))
                .isNotEqualTo(articleNumberService.sequenceNameForOffice(officeB.getId()));
    }

    @Test
    void overwritesNumberProvidedOnCreate() {
        EditorialOffice office = createOffice();
        Membership author = createAuthor(office);

        Article article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Preset number");
        article.setAuthor(author);
        article.setSource(ArticleSource.PASTE);
        article.setNumber(99L);
        article = dataManager.save(article);
        articles.add(article);

        assertThat(article.getNumber()).isEqualTo(1L);
    }

    @Test
    void rejectsChangingStoredNumber() {
        EditorialOffice office = createOffice();
        Membership author = createAuthor(office);
        Article article = saveArticle(office, author);

        article.setNumber(article.getNumber() + 100);
        assertThatThrownBy(() -> dataManager.save(article))
                .isInstanceOf(CustomValidationException.class)
                .hasMessageContaining("Article number cannot be changed");

        Article reloaded = dataManager.load(Article.class).id(article.getId()).one();
        assertThat(reloaded.getNumber()).isEqualTo(1L);
    }

    @Test
    void doesNotReuseNumberAfterDeletingLatestArticle() {
        EditorialOffice office = createOffice();
        Membership author = createAuthor(office);

        Article first = saveArticle(office, author);
        Article second = saveArticle(office, author);
        Article third = saveArticle(office, author);
        assertThat(third.getNumber()).isEqualTo(3L);

        dataManager.remove(third);
        articles.remove(third);

        Article fourth = saveArticle(office, author);
        assertThat(fourth.getNumber()).isEqualTo(4L);
        assertThat(first.getNumber()).isEqualTo(1L);
        assertThat(second.getNumber()).isEqualTo(2L);
    }

    @Test
    void assignsNumberWhenSavedThroughRepository() {
        EditorialOffice office = createOffice();
        Membership author = createAuthor(office);

        Article article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Repository article");
        article.setAuthor(author);
        article.setSource(ArticleSource.PASTE);
        article = articleRepository.save(article);
        articles.add(article);

        assertThat(article.getNumber()).isEqualTo(1L);
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.prepareOfficeTeardown(dataManager, offices);
        articles.forEach(this::removeIfPresent);
        memberships.forEach(this::removeIfPresent);
        offices.forEach(this::removeIfPresent);
        articles.clear();
        memberships.clear();
        offices.clear();
    }

    private EditorialOffice createOffice() {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Article number test office");
        office.setSlug("article-number-" + System.nanoTime());
        office = dataManager.save(office);
        offices.add(office);
        return office;
    }

    private Membership createAuthor(EditorialOffice office) {
        User admin = (User) userRepository.loadUserByUsername("admin");
        Membership membership = dataManager.create(Membership.class);
        membership.setUser(admin);
        membership.setOffice(office);
        membership.setRole(MembershipRole.AUTHOR);
        membership = dataManager.save(membership);
        memberships.add(membership);
        return membership;
    }

    private Article saveArticle(EditorialOffice office, Membership author) {
        Article article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Article " + System.nanoTime());
        article.setAuthor(author);
        article.setSource(ArticleSource.PASTE);
        article = dataManager.save(article);
        articles.add(article);
        return article;
    }

    private void removeIfPresent(Object entity) {
        if (entity instanceof com.digitilius.editoriallab.entity.BasicEntity basic && basic.getId() != null) {
            dataManager.load(entity.getClass()).id(basic.getId()).optional().ifPresent(dataManager::remove);
        }
    }
}