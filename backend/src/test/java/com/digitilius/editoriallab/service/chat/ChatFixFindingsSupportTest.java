// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.chat;

import com.digitilius.editoriallab.checks.anchor.AnchorResolver;
import com.digitilius.editoriallab.checks.anchor.ResolvedAnchor;
import com.digitilius.editoriallab.checks.input.CheckInputService;
import com.digitilius.editoriallab.checks.model.AnchorDraft;
import com.digitilius.editoriallab.checks.model.TextBlock;
import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.document.DocumentTextIndex;
import com.digitilius.editoriallab.entity.Anchor;
import com.digitilius.editoriallab.entity.AnchorStatus;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingStatus;
import com.digitilius.editoriallab.entity.FindingType;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.VersionReason;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.security.UserRepository;
import io.jmix.data.PersistenceHints;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
class ChatFixFindingsSupportTest {

    private static final String PARAGRAPH_ID = "b_p1a0000002";
    private static final String SAMPLE_HASH = "c".repeat(64);

    @Autowired
    ChatFixFindingsSupport support;

    @Autowired
    DataManager dataManager;

    @Autowired
    DocumentProcessor documentProcessor;

    @Autowired
    CheckInputService checkInputService;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    UserRepository userRepository;

    EditorialOffice office;
    Membership membership;
    Article article;
    TextVersion v1;
    Finding openFinding;
    Finding rejectedFinding;

    @BeforeEach
    void setUp() throws Exception {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = dataManager.create(EditorialOffice.class);
        office.setName("Fix findings support");
        office.setSlug("fix-findings-support-" + System.nanoTime());
        office = dataManager.save(office);

        membership = dataManager.create(Membership.class);
        membership.setUser(admin);
        membership.setOffice(office);
        membership.setRole(MembershipRole.AUTHOR);
        membership = dataManager.save(membership);

        article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Article");
        article.setAuthor(membership);
        article.setSource(ArticleSource.PASTE);
        article = dataManager.save(article);

        String docJson = loadExampleDocumentJson();
        v1 = dataManager.create(TextVersion.class);
        v1.setArticle(article);
        v1.setOffice(office);
        v1.setNumber(1);
        v1.setDocument(docJson);
        v1.setPlainText(documentProcessor.indexCommittedDocument(v1.getDocument()).plainText());
        v1.setHash(SAMPLE_HASH);
        v1.setReason(VersionReason.MANUAL);
        v1.setCommittedBy(membership);
        v1 = dataManager.save(v1);

        article.setCurrentVersion(v1);
        article = dataManager.save(article);

        openFinding = seedFinding(v1, PARAGRAPH_ID, "KRaft", FindingStatus.OPEN, "{\"replace\":\"fix\"}");
        rejectedFinding = seedFinding(v1, PARAGRAPH_ID, "3.7", FindingStatus.REJECTED, null);
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.prepareOfficeTeardown(dataManager, List.of(office));
        UUID officeId = office.getId();
        removeAll(Anchor.class, "select e from editlab_Anchor e where e.office.id = :officeId", officeId);
        removeAll(Finding.class, "select e from editlab_Finding e where e.office.id = :officeId", officeId);
        List<Article> articles = dataManager.load(Article.class)
                .query("select e from editlab_Article e where e.office.id = :officeId")
                .parameter("officeId", officeId)
                .list();
        for (Article a : articles) {
            a.setCurrentVersion(null);
            dataManager.save(a);
        }
        removeAll(TextVersion.class, "select e from editlab_TextVersion e where e.office.id = :officeId", officeId);
        for (Article a : articles) {
            dataManager.load(Article.class).id(a.getId()).optional().ifPresent(this::remove);
        }
        removeAll(Membership.class, "select e from editlab_Membership e where e.office.id = :officeId", officeId);
        dataManager.load(EditorialOffice.class).id(officeId).optional().ifPresent(this::remove);
    }

    private <T> void removeAll(Class<T> type, String query, UUID officeId) {
        dataManager.load(type).query(query).parameter("officeId", officeId).list().forEach(this::remove);
    }

    private void remove(Object entity) {
        dataManager.save(new SaveContext().removing(entity).setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
    }

    @Test
    void loadsOpenFindingForArticleInRequestOrder() throws Exception {
        Finding second = seedFinding(v1, PARAGRAPH_ID, "3.7", FindingStatus.IN_PROGRESS, null);
        Article loaded = reloadArticleWithCurrentVersion();

        Optional<ChatFixFindingsSupport.FixFindingsBundle> bundle = support.resolveForPostStep(
                loaded, List.of(second.getId(), openFinding.getId()));

        assertThat(bundle).isPresent();
        assertThat(bundle.get().findings()).hasSize(2);
        assertThat(bundle.get().findings().get(0).id()).isEqualTo(second.getId());
        assertThat(bundle.get().findings().get(1).id()).isEqualTo(openFinding.getId());
        assertThat(bundle.get().anchorBlockIds()).contains(PARAGRAPH_ID);

        String json = support.findingsJson(bundle.get());
        JsonNode array = objectMapper.readTree(json);
        assertThat(array).hasSize(2);
        JsonNode first = array.get(0);
        assertThat(first.path("id").asString()).isEqualTo(second.getId().toString());
        assertThat(first.path("type").asString()).isEqualTo(FindingType.STYLE.getId());
        assertThat(first.path("severity").asString()).isEqualTo("advisory");
        assertThat(first.path("anchors").get(0).path("quote").asString()).isEqualTo("3.7");
    }

    @Test
    void unknownIdIgnoredAndForeignArticleFindingExcluded() throws Exception {
        Article otherArticle = dataManager.create(Article.class);
        otherArticle.setOffice(office);
        otherArticle.setTitle("Other");
        otherArticle.setSource(ArticleSource.PASTE);
        otherArticle.setAuthor(membership);
        otherArticle = dataManager.save(otherArticle);
        TextVersion otherVersion = dataManager.create(TextVersion.class);
        otherVersion.setArticle(otherArticle);
        otherVersion.setOffice(office);
        otherVersion.setNumber(1);
        otherVersion.setDocument(loadExampleDocumentJson());
        otherVersion.setPlainText(documentProcessor.indexCommittedDocument(otherVersion.getDocument()).plainText());
        otherVersion.setHash(SAMPLE_HASH);
        otherVersion.setReason(VersionReason.MANUAL);
        otherVersion.setCommittedBy(membership);
        otherVersion = dataManager.save(otherVersion);
        otherArticle.setCurrentVersion(otherVersion);
        dataManager.save(otherArticle);
        Finding foreign = seedFinding(otherVersion, PARAGRAPH_ID, "KRaft", FindingStatus.OPEN, null);

        Article loaded = reloadArticleWithCurrentVersion();
        Optional<ChatFixFindingsSupport.FixFindingsBundle> bundle = support.resolveForPostStep(
                loaded, List.of(foreign.getId(), UUID.randomUUID(), openFinding.getId()));

        assertThat(bundle).isPresent();
        assertThat(bundle.get().findings()).hasSize(1);
        assertThat(bundle.get().findings().getFirst().id()).isEqualTo(openFinding.getId());
    }

    @Test
    void nonOpenFindingExcludedYieldsEmptyWhenOnlyRejected() {
        Article loaded = reloadArticleWithCurrentVersion();
        assertThat(support.resolveForPostStep(loaded, List.of(rejectedFinding.getId()))).isEmpty();
    }

    @Test
    void noCurrentVersionYieldsEmpty() {
        article.setCurrentVersion(null);
        dataManager.save(article);
        Article loaded = dataManager.load(Article.class).id(article.getId()).one();
        assertThat(support.resolveForPostStep(loaded, List.of(openFinding.getId()))).isEmpty();
    }

    @Test
    void anchorsOnlyFromCurrentVersion() throws Exception {
        TextVersion v2 = dataManager.create(TextVersion.class);
        v2.setArticle(article);
        v2.setOffice(office);
        v2.setNumber(2);
        v2.setDocument(loadExampleDocumentJson());
        v2.setPlainText(documentProcessor.indexCommittedDocument(v2.getDocument()).plainText());
        v2.setHash(SAMPLE_HASH);
        v2.setReason(VersionReason.MANUAL);
        v2.setCommittedBy(membership);
        v2 = dataManager.save(v2);
        article.setCurrentVersion(v2);
        dataManager.save(article);

        Article loaded = reloadArticleWithCurrentVersion();
        assertThat(support.resolveForPostStep(loaded, List.of(openFinding.getId()))).isEmpty();
    }

    @Test
    void suggestionJsonParsedToReplaceText() throws Exception {
        Article loaded = reloadArticleWithCurrentVersion();
        Optional<ChatFixFindingsSupport.FixFindingsBundle> bundle =
                support.resolveForPostStep(loaded, List.of(openFinding.getId()));
        assertThat(bundle).isPresent();
        assertThat(bundle.get().findings().getFirst().suggestion()).isEqualTo("fix");

        String json = support.findingsJson(bundle.get());
        assertThat(objectMapper.readTree(json).get(0).path("suggestion").asString()).isEqualTo("fix");
    }

    private Article reloadArticleWithCurrentVersion() {
        return dataManager.load(Article.class)
                .id(article.getId())
                .fetchPlan(fp -> fp.addFetchPlan(io.jmix.core.FetchPlan.BASE).add("currentVersion"))
                .one();
    }

    private Finding seedFinding(
            TextVersion version,
            String blockId,
            String quoteSubstring,
            FindingStatus status,
            String suggestion)
            throws Exception {
        DocumentTextIndex index = checkInputService.indexTextVersion(version);
        TextBlock block = index.blocks().stream()
                .filter(b -> b.blockId().equals(blockId))
                .map(b -> new TextBlock(b.blockId(), b.type(), b.text()))
                .findFirst()
                .orElseThrow();
        int start = block.text().indexOf(quoteSubstring);
        assertThat(start).isGreaterThanOrEqualTo(0);
        ResolvedAnchor resolved = AnchorResolver.resolveByOffsets(
                new AnchorDraft.ByOffsets(blockId, start, start + quoteSubstring.length()),
                Map.of(blockId, block));

        Finding finding = dataManager.create(Finding.class);
        finding.setArticle(version.getArticle());
        finding.setOffice(version.getOffice());
        finding.setType(FindingType.STYLE);
        finding.setSeverity(FindingSeverity.ADVISORY);
        finding.setTitle("Title");
        finding.setExplanation("Explain");
        finding.setSuggestion(suggestion);
        finding.setAutoFix(false);
        finding.setStatus(status);
        finding.setNeedsRecheck(false);

        Anchor anchor = dataManager.create(Anchor.class);
        anchor.setFinding(finding);
        anchor.setOffice(version.getOffice());
        anchor.setTextVersion(version);
        anchor.setBlockId(resolved.blockId());
        anchor.setStartOffset(resolved.startOffset());
        anchor.setEndOffset(resolved.endOffset());
        anchor.setQuote(resolved.quote());
        anchor.setStatus(AnchorStatus.EXACT);

        dataManager.save(new SaveContext().saving(finding, anchor));
        return finding;
    }

    private String loadExampleDocumentJson() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/documents/document-example.json")) {
            assertThat(in).isNotNull();
            return documentProcessor.normalize(objectMapper.readTree(in)).json();
        }
    }
}