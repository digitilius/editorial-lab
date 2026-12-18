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

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
public class Step33DiscussionMemoryEntitiesTest {

    private static final String SAMPLE_DOCUMENT = "{\"schemaVersion\":1}";
    private static final String SAMPLE_HASH = "c".repeat(64);

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    EditorialOffice office;
    Membership membership;
    Article article;
    TextVersion textVersion;
    Finding finding;
    Discussion topDiscussion;
    Discussion replyDiscussion;
    Discussion articleDiscussion;
    EditorialMemory officeMemoryWithQuote;
    EditorialMemory officeMemoryWithFinding;
    EditorialMemory articleMemory;

    @Test
    void savesAndLoadsDiscussionsAndEditorialMemory() {
        User admin = (User) userRepository.loadUserByUsername("admin");

        office = dataManager.create(EditorialOffice.class);
        office.setName("Discussion memory test office");
        office.setSlug("discussion-memory-test-" + System.nanoTime());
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
        textVersion.setPlainText("plain text");
        textVersion.setHash(SAMPLE_HASH);
        textVersion.setReason(VersionReason.MANUAL);
        textVersion.setCommittedBy(membership);
        textVersion = dataManager.save(textVersion);

        finding = dataManager.create(Finding.class);
        finding.setArticle(article);
        finding.setOffice(article.getOffice());
        finding.setType(FindingType.COMMENT);
        finding.setSeverity(FindingSeverity.ADVISORY);
        finding.setTitle("Finding for discussion");
        finding.setStatus(FindingStatus.OPEN);
        finding.setFingerprint("fp-discussion-1");
        finding = dataManager.save(finding);

        topDiscussion = dataManager.create(Discussion.class);
        topDiscussion.setArticle(article);
        topDiscussion.setOffice(article.getOffice());
        topDiscussion.setFinding(finding);
        topDiscussion.setAuthor(membership);
        topDiscussion.setText("Top-level comment on finding");
        topDiscussion.setResolved(false);
        topDiscussion = dataManager.save(topDiscussion);

        replyDiscussion = dataManager.create(Discussion.class);
        replyDiscussion.setArticle(article);
        replyDiscussion.setOffice(article.getOffice());
        replyDiscussion.setFinding(finding);
        replyDiscussion.setAuthor(membership);
        replyDiscussion.setParent(topDiscussion);
        replyDiscussion.setText("Reply in thread");
        replyDiscussion.setResolved(false);
        replyDiscussion = dataManager.save(replyDiscussion);

        articleDiscussion = dataManager.create(Discussion.class);
        articleDiscussion.setArticle(article);
        articleDiscussion.setOffice(article.getOffice());
        articleDiscussion.setFinding(null);
        articleDiscussion.setAuthor(membership);
        articleDiscussion.setText("Article-wide discussion");
        articleDiscussion.setResolved(true);
        articleDiscussion = dataManager.save(articleDiscussion);

        officeMemoryWithQuote = dataManager.create(EditorialMemory.class);
        officeMemoryWithQuote.setOffice(office);
        officeMemoryWithQuote.setFingerprint("fp-office-null-finding");
        officeMemoryWithQuote.setCheckType(CheckType.STYLE);
        officeMemoryWithQuote.setScope(MemoryScope.OFFICE);
        officeMemoryWithQuote.setDecision(MemoryDecision.DO_NOT_SHOW);
        officeMemoryWithQuote.setCreatedByMembership(membership);
        officeMemoryWithQuote.setSourceFinding(null);
        officeMemoryWithQuote.setQuote("Snapshot quote for office memory");
        officeMemoryWithQuote = dataManager.save(officeMemoryWithQuote);

        officeMemoryWithFinding = dataManager.create(EditorialMemory.class);
        officeMemoryWithFinding.setOffice(office);
        officeMemoryWithFinding.setFingerprint("fp-office-with-finding");
        officeMemoryWithFinding.setCheckType(CheckType.FACTS);
        officeMemoryWithFinding.setScope(MemoryScope.OFFICE);
        officeMemoryWithFinding.setCreatedByMembership(membership);
        officeMemoryWithFinding.setSourceFinding(finding);
        officeMemoryWithFinding = dataManager.save(officeMemoryWithFinding);

        articleMemory = dataManager.create(EditorialMemory.class);
        articleMemory.setOffice(office);
        articleMemory.setFingerprint("fp-article-scope");
        articleMemory.setCheckType(CheckType.GLOSSARY);
        articleMemory.setScope(MemoryScope.ARTICLE);
        articleMemory.setDecision(MemoryDecision.DO_NOT_SHOW);
        articleMemory.setCreatedByMembership(membership);
        articleMemory.setSourceFinding(finding);
        articleMemory.setQuote("Article-scoped quote");
        articleMemory = dataManager.save(articleMemory);

        Discussion loadedTop =
                dataManager.load(Discussion.class).id(topDiscussion.getId()).one();
        Discussion loadedReply = dataManager.load(Discussion.class).id(replyDiscussion.getId()).one();
        Discussion loadedArticle =
                dataManager.load(Discussion.class).id(articleDiscussion.getId()).one();
        EditorialMemory loadedOfficeQuote =
                dataManager.load(EditorialMemory.class).id(officeMemoryWithQuote.getId()).one();
        EditorialMemory loadedOfficeFinding =
                dataManager.load(EditorialMemory.class).id(officeMemoryWithFinding.getId()).one();
        EditorialMemory loadedArticleMemory =
                dataManager.load(EditorialMemory.class).id(articleMemory.getId()).one();

        assertThat(loadedTop.getOffice().getId()).isEqualTo(article.getOffice().getId());
        assertThat(loadedTop.getArticle().getId()).isEqualTo(article.getId());
        assertThat(loadedTop.getFinding().getId()).isEqualTo(finding.getId());
        assertThat(loadedTop.getAuthor().getId()).isEqualTo(membership.getId());
        assertThat(loadedTop.getText()).isEqualTo("Top-level comment on finding");
        assertThat(loadedTop.getResolved()).isFalse();
        assertThat(loadedTop.getParent()).isNull();

        assertThat(loadedReply.getParent().getId()).isEqualTo(topDiscussion.getId());
        assertThat(loadedReply.getFinding().getId()).isEqualTo(finding.getId());
        assertThat(loadedReply.getText()).isEqualTo("Reply in thread");

        assertThat(loadedArticle.getFinding()).isNull();
        assertThat(loadedArticle.getText()).isEqualTo("Article-wide discussion");
        assertThat(loadedArticle.getResolved()).isTrue();
        assertThat(loadedArticle.getOffice().getId()).isEqualTo(office.getId());

        assertThat(loadedOfficeQuote.getScope()).isEqualTo(MemoryScope.OFFICE);
        assertThat(loadedOfficeQuote.getDecision()).isEqualTo(MemoryDecision.DO_NOT_SHOW);
        assertThat(loadedOfficeQuote.getCheckType()).isEqualTo(CheckType.STYLE);
        assertThat(loadedOfficeQuote.getFingerprint()).isEqualTo("fp-office-null-finding");
        assertThat(loadedOfficeQuote.getSourceFinding()).isNull();
        assertThat(loadedOfficeQuote.getQuote()).isEqualTo("Snapshot quote for office memory");
        assertThat(loadedOfficeQuote.getCreatedByMembership().getId()).isEqualTo(membership.getId());
        assertThat(loadedOfficeQuote.getOffice().getId()).isEqualTo(office.getId());

        assertThat(loadedOfficeFinding.getScope()).isEqualTo(MemoryScope.OFFICE);
        assertThat(loadedOfficeFinding.getSourceFinding().getId()).isEqualTo(finding.getId());
        assertThat(loadedOfficeFinding.getDecision()).isEqualTo(MemoryDecision.DO_NOT_SHOW);

        assertThat(loadedArticleMemory.getScope()).isEqualTo(MemoryScope.ARTICLE);
        assertThat(loadedArticleMemory.getSourceFinding().getId()).isEqualTo(finding.getId());
        assertThat(loadedArticleMemory.getCheckType()).isEqualTo(CheckType.GLOSSARY);
        assertThat(loadedArticleMemory.getQuote()).isEqualTo("Article-scoped quote");

        assertThat(MemoryScope.fromId("article")).isEqualTo(MemoryScope.ARTICLE);
        assertThat(MemoryScope.fromId("office")).isEqualTo(MemoryScope.OFFICE);
        assertThat(MemoryDecision.fromId("do_not_show")).isEqualTo(MemoryDecision.DO_NOT_SHOW);
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.deleteForOffices(dataManager, List.of(office));
        removeFresh(articleMemory);
        removeFresh(officeMemoryWithFinding);
        removeFresh(officeMemoryWithQuote);
        removeFresh(replyDiscussion);
        removeFresh(topDiscussion);
        removeFresh(articleDiscussion);
        removeFresh(finding);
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