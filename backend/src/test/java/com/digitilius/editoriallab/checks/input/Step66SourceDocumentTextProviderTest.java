// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.input;

import static org.assertj.core.api.Assertions.assertThat;
import com.digitilius.editoriallab.checks.model.SourceDocText;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.SourceDocument;
import com.digitilius.editoriallab.entity.SourceDocumentKind;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.VersionReason;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.security.UserRepository;
import io.jmix.data.PersistenceHints;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class Step66SourceDocumentTextProviderTest {

    private static final String SAMPLE_HASH = "e".repeat(64);

    @Autowired
    SourceDocumentTextProvider provider;

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    EditorialOffice office;

    @AfterEach
    void tearDown() {
        if (office != null && office.getId() != null) {
            String byOffice = " where x.office.id = :officeId";
            removeAll(SourceDocument.class, "select x from editlab_SourceDocument x" + byOffice);
            dataManager.load(Article.class)
                    .query("select x from editlab_Article x" + byOffice)
                    .parameter("officeId", office.getId())
                    .list()
                    .forEach(article -> {
                        article.setCurrentVersion(null);
                        dataManager.save(new SaveContext()
                                .saving(article)
                                .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
                    });
            removeAll(TextVersion.class, "select x from editlab_TextVersion x" + byOffice);
            removeAll(Article.class, "select x from editlab_Article x" + byOffice);
            removeAll(Membership.class, "select x from editlab_Membership x" + byOffice);
            TestEventCleanup.deleteForOffices(dataManager, List.of(office));
            dataManager.load(EditorialOffice.class).id(office.getId()).optional().ifPresent(dataManager::remove);
        }
        office = null;
    }

    @Test
    void ordersByAddedAtThenId() {
        ArticleFixture fixture = seedArticle();
        OffsetDateTime earlier = OffsetDateTime.parse("2026-02-01T10:00:00+03:00");
        OffsetDateTime later = OffsetDateTime.parse("2026-02-02T10:00:00+03:00");
        SourceDocument first = saveNote(fixture, "First", "alpha", earlier);
        SourceDocument second = saveNote(fixture, "Second", "beta", later);

        List<SourceDocText> texts = provider.textsForArticle(fixture.article().getId(), fixture.version().getId());

        assertThat(texts).extracting(SourceDocText::sourceDocumentId)
                .containsExactly(first.getId(), second.getId());
    }

    @Test
    void skipsNullBlankOrWhitespaceOnlyText() {
        ArticleFixture fixture = seedArticle();
        saveNote(fixture, "Kept", "usable body", OffsetDateTime.now());
        saveNoteWithText(fixture, "Null text", null);
        saveNoteWithText(fixture, "Empty", "");
        saveNoteWithText(fixture, "Spaces", "   ");

        List<SourceDocText> texts = provider.textsForArticle(fixture.article().getId(), fixture.version().getId());

        assertThat(texts).hasSize(1);
        assertThat(texts.getFirst().title()).isEqualTo("Kept");
        assertThat(texts.getFirst().plainText()).isEqualTo("usable body");
    }

    @Test
    void mapsIdTitleAndTextWithoutTrimming() {
        ArticleFixture fixture = seedArticle();
        String preserved = "  line one\n  line two  ";
        SourceDocument note = saveNote(fixture, "My title", preserved, OffsetDateTime.now());

        SourceDocText mapped = provider.textsForArticle(fixture.article().getId(), fixture.version().getId())
                .getFirst();

        assertThat(mapped.sourceDocumentId()).isEqualTo(note.getId());
        assertThat(mapped.title()).isEqualTo("My title");
        assertThat(mapped.plainText()).isEqualTo(preserved);
    }

    @Test
    void returnsOnlySourcesForRequestedArticle() {
        ArticleFixture fixtureA = seedArticle();
        ArticleFixture fixtureB = seedArticleOnSameOffice(fixtureA);
        saveNote(fixtureA, "A note", "text A", OffsetDateTime.now());
        saveNote(fixtureB, "B note", "text B", OffsetDateTime.now());

        List<SourceDocText> texts = provider.textsForArticle(fixtureA.article().getId(), fixtureA.version().getId());

        assertThat(texts).hasSize(1);
        assertThat(texts.getFirst().title()).isEqualTo("A note");
        assertThat(texts.getFirst().plainText()).isEqualTo("text A");
    }

    private ArticleFixture seedArticle() {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = dataManager.create(EditorialOffice.class);
        office.setName("Step66 provider");
        office.setSlug("step66-prov-" + System.nanoTime());
        office = dataManager.save(office);

        Membership membership = dataManager.create(Membership.class);
        membership.setUser(admin);
        membership.setOffice(office);
        membership.setRole(MembershipRole.AUTHOR);
        membership = dataManager.save(membership);

        Article article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Step66 article");
        article.setAuthor(membership);
        article.setSource(ArticleSource.PASTE);
        article = dataManager.save(article);

        TextVersion version = dataManager.create(TextVersion.class);
        version.setArticle(article);
        version.setOffice(office);
        version.setNumber(1);
        version.setDocument("{}");
        version.setPlainText("plain");
        version.setHash(SAMPLE_HASH);
        version.setReason(VersionReason.MANUAL);
        version.setCommittedBy(membership);
        version = dataManager.save(version);
        article.setCurrentVersion(version);
        article = dataManager.save(article);

        return new ArticleFixture(article, version, membership);
    }

    private ArticleFixture seedArticleOnSameOffice(ArticleFixture existing) {
        Membership membership = existing.membership();

        Article article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Step66 other article");
        article.setAuthor(membership);
        article.setSource(ArticleSource.PASTE);
        article = dataManager.save(article);

        TextVersion version = dataManager.create(TextVersion.class);
        version.setArticle(article);
        version.setOffice(office);
        version.setNumber(1);
        version.setDocument("{}");
        version.setPlainText("plain");
        version.setHash(SAMPLE_HASH);
        version.setReason(VersionReason.MANUAL);
        version.setCommittedBy(membership);
        version = dataManager.save(version);
        article.setCurrentVersion(version);
        article = dataManager.save(article);

        return new ArticleFixture(article, version, membership);
    }

    private SourceDocument saveNote(
            ArticleFixture fixture, String title, String text, OffsetDateTime addedAt) {
        return saveNoteWithText(fixture, title, text, addedAt);
    }

    private SourceDocument saveNoteWithText(ArticleFixture fixture, String title, String text) {
        return saveNoteWithText(fixture, title, text, OffsetDateTime.now());
    }

    private SourceDocument saveNoteWithText(
            ArticleFixture fixture, String title, String text, OffsetDateTime addedAt) {
        SourceDocument source = dataManager.create(SourceDocument.class);
        source.setArticle(fixture.article());
        source.setOffice(office);
        source.setKind(SourceDocumentKind.NOTE);
        source.setTitle(title);
        source.setText(text);
        source.setAddedBy(fixture.membership());
        source.setAddedAt(addedAt);
        return dataManager.save(source);
    }

    private <T> void removeAll(Class<T> type, String jpql) {
        dataManager.load(type)
                .query(jpql)
                .parameter("officeId", office.getId())
                .list()
                .forEach(entity -> dataManager.save(new SaveContext()
                        .removing(entity)
                        .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
    }

    private record ArticleFixture(Article article, TextVersion version, Membership membership) {}
}
