// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;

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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Integration test for the step 1.3.1 entities: Article, TextVersion, enums and constraints.
 */
@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
public class Step13EntitiesTest {

    private static final String SAMPLE_DOCUMENT = "{\"schemaVersion\":1}";
    private static final String SAMPLE_HASH = "a".repeat(64);

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    EditorialOffice office;
    Membership membership;
    Article article;
    TextVersion version1;
    TextVersion version2;

    @Test
    void savesAndLoadsArticleWithTwoVersions() {
        User admin = (User) userRepository.loadUserByUsername("admin");

        office = dataManager.create(EditorialOffice.class);
        office.setName("Article test office");
        office.setSlug("article-test-" + System.nanoTime());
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

        version1 = newVersion(dataManager, article, office, membership, 1, VersionReason.MANUAL, null);
        version1 = dataManager.save(version1);

        version2 = newVersion(dataManager, article, office, membership, 2, VersionReason.HANDOVER, AuthorKind.AGENT);
        version2 = dataManager.save(version2);

        article.setCurrentVersion(version2);
        article = dataManager.save(article);

        Article loaded = dataManager.load(Article.class).id(article.getId()).one();
        TextVersion loadedV1 = dataManager.load(TextVersion.class).id(version1.getId()).one();
        TextVersion loadedV2 = dataManager.load(TextVersion.class).id(version2.getId()).one();

        assertThat(loaded.getNumber()).isEqualTo(1L);
        assertThat(loaded.getState()).isEqualTo(ArticleState.DRAFT);
        assertThat(loaded.getSource()).isEqualTo(ArticleSource.PASTE);
        assertThat(loaded.getDraftRevision()).isZero();
        assertThat(loaded.getWorkingDraftDirty()).isFalse();
        assertThat(loaded.getCreatedBy()).isEqualTo("admin");
        assertThat(loaded.getCurrentVersion().getId()).isEqualTo(version2.getId());

        assertThat(loadedV1.getReason()).isEqualTo(VersionReason.MANUAL);
        assertThat(loadedV1.getAuthorKind()).isEqualTo(AuthorKind.HUMAN);
        assertThat(loadedV2.getReason()).isEqualTo(VersionReason.HANDOVER);
        assertThat(loadedV2.getAuthorKind()).isEqualTo(AuthorKind.AGENT);
        assertThat(loadedV2.getOffice().getId()).isEqualTo(office.getId());

        assertThat(ArticleState.fromId(ArticleState.REVIEW.getId())).isEqualTo(ArticleState.REVIEW);
        assertThat(ArticleSource.fromId("paste")).isEqualTo(ArticleSource.PASTE);
        assertThat(VersionReason.fromId("handover")).isEqualTo(VersionReason.HANDOVER);
        assertThat(AuthorKind.fromId("human")).isEqualTo(AuthorKind.HUMAN);

        TextVersion duplicateNumber =
                newVersion(dataManager, article, office, membership, 2, VersionReason.MANUAL, null);
        assertThatThrownBy(() -> dataManager.save(duplicateNumber))
                .isInstanceOf(RuntimeException.class);
    }

    private static TextVersion newVersion(
            DataManager dataManager,
            Article article,
            EditorialOffice office,
            Membership committedBy,
            int number,
            VersionReason reason,
            AuthorKind authorKind
    ) {
        TextVersion textVersion = dataManager.create(TextVersion.class);
        textVersion.setArticle(article);
        textVersion.setOffice(office);
        textVersion.setNumber(number);
        textVersion.setDocument(SAMPLE_DOCUMENT);
        textVersion.setPlainText("plain");
        textVersion.setHash(SAMPLE_HASH);
        textVersion.setReason(reason);
        textVersion.setCommittedBy(committedBy);
        if (authorKind != null) {
            textVersion.setAuthorKind(authorKind);
        }
        return textVersion;
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.deleteForOffices(dataManager, List.of(office));
        if (article != null) {
            dataManager.load(Article.class).id(article.getId()).optional().ifPresent(reloaded -> {
                if (reloaded.getCurrentVersion() != null) {
                    reloaded.setCurrentVersion(null);
                    dataManager.save(reloaded);
                }
            });
        }
        removeFresh(version2);
        removeFresh(version1);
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