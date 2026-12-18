// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.input;

import com.digitilius.editoriallab.checks.anchor.AnchorResolver;
import com.digitilius.editoriallab.checks.model.AnchorDraft;
import com.digitilius.editoriallab.checks.model.CheckInput;
import com.digitilius.editoriallab.checks.model.TextBlock;
import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.document.NormalizedDocument;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleProfile;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.DictionaryKind;
import com.digitilius.editoriallab.entity.EditorialMemory;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingStatus;
import com.digitilius.editoriallab.entity.FindingType;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.MemoryDecision;
import com.digitilius.editoriallab.entity.MemoryScope;
import com.digitilius.editoriallab.entity.OfficeSettings;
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
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class Step37CheckInputServiceTest {

    private static final String EXPECTED_EXAMPLE_PLAIN_TEXT =
            "Почему Kafka не очередь\n\n"
                    + "В версии 3.7 появился KRaft.\n\n"
                    + "без ZooKeeper\n\n"
                    + "Рис. 1. Кластер на KRaft";

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    @Autowired
    DocumentProcessor documentProcessor;

    @Autowired
    CheckInputService checkInputService;

    EditorialOffice office;
    Membership membership;
    Article article;
    Article otherArticle;
    ArticleProfile profile;
    TextVersion textVersion;
    Dictionary styleguide;
    Dictionary glossary;
    Dictionary stopwords;
    OfficeSettings officeSettings;
    Finding findingOnArticle;
    Finding findingOnOtherArticle;
    EditorialMemory officeMemoryNullFinding;
    EditorialMemory articleMemory;
    EditorialMemory otherArticleMemory;
    EditorialMemory orphanArticleMemory;
    CheckRun changedBlocksRun;
    CheckRun fullScopeRun;

    @Test
    void buildsCheckInputFromRun() throws Exception {
        User admin = (User) userRepository.loadUserByUsername("admin");
        NormalizedDocument normalized = documentProcessor.normalize(loadExampleDocument());

        office = dataManager.create(EditorialOffice.class);
        office.setName("Check input test office");
        office.setSlug("check-input-test-" + System.nanoTime());
        office = dataManager.save(office);

        membership = dataManager.create(Membership.class);
        membership.setUser(admin);
        membership.setOffice(office);
        membership.setRole(MembershipRole.AUTHOR);
        membership = dataManager.save(membership);

        profile = dataManager.create(ArticleProfile.class);
        profile.setOffice(office);
        profile.setName("Test platform");
        profile = dataManager.save(profile);

        article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Check input article");
        article.setAuthor(membership);
        article.setSource(ArticleSource.PASTE);
        article.setRequirementsText("Use short sentences.");
        article.setProfile(profile);
        article = dataManager.save(article);

        otherArticle = dataManager.create(Article.class);
        otherArticle.setOffice(office);
        otherArticle.setTitle("Other article");
        otherArticle.setAuthor(membership);
        otherArticle.setSource(ArticleSource.PASTE);
        otherArticle = dataManager.save(otherArticle);

        textVersion = dataManager.create(TextVersion.class);
        textVersion.setArticle(article);
        textVersion.setOffice(office);
        textVersion.setNumber(1);
        textVersion.setDocument(normalized.json());
        textVersion.setPlainText(normalized.plainText());
        textVersion.setHash("d".repeat(64));
        textVersion.setReason(VersionReason.MANUAL);
        textVersion.setCommittedBy(membership);
        textVersion = dataManager.save(textVersion);

        styleguide = dictionary(DictionaryKind.STYLEGUIDE, "Office styleguide");
        glossary = dictionary(DictionaryKind.GLOSSARY, "Office glossary");
        stopwords = dictionary(DictionaryKind.STOPWORDS, "Banned words");
        dictionaryEntry(styleguide, "term-sg", "preferred-sg");
        dictionaryEntry(glossary, "Kafka", "Apache Kafka");
        dictionaryEntry(stopwords, "spam", null);

        officeSettings = dataManager.create(OfficeSettings.class);
        officeSettings.setOffice(office);
        officeSettings.setTypographyRules("{\"quotes\":\"ru\"}");
        officeSettings.setStyleguide(styleguide);
        officeSettings.setGlossary(glossary);
        officeSettings = dataManager.save(officeSettings);

        findingOnArticle = finding(article, "fp-article-finding");
        findingOnOtherArticle = finding(otherArticle, "fp-other-article");

        officeMemoryNullFinding =
                memory("fp-office-null-finding", MemoryScope.OFFICE, MemoryDecision.DO_NOT_SHOW, null);
        officeMemoryNullFinding = dataManager.save(officeMemoryNullFinding);

        articleMemory = memory("fp-article-scope", MemoryScope.ARTICLE, MemoryDecision.DO_NOT_SHOW, findingOnArticle);
        articleMemory = dataManager.save(articleMemory);

        otherArticleMemory =
                memory("fp-other-article", MemoryScope.ARTICLE, MemoryDecision.DO_NOT_SHOW, findingOnOtherArticle);
        otherArticleMemory = dataManager.save(otherArticleMemory);

        orphanArticleMemory = dataManager.create(EditorialMemory.class);
        orphanArticleMemory.setOffice(office);
        orphanArticleMemory.setFingerprint("fp-orphan-article");
        orphanArticleMemory.setCheckType(CheckType.STYLE);
        orphanArticleMemory.setScope(MemoryScope.ARTICLE);
        orphanArticleMemory.setDecision(MemoryDecision.DO_NOT_SHOW);
        orphanArticleMemory.setCreatedByMembership(membership);
        orphanArticleMemory.setSourceFinding(null);
        orphanArticleMemory = dataManager.save(orphanArticleMemory);

        changedBlocksRun = dataManager.create(CheckRun.class);
        changedBlocksRun.setArticle(article);
        changedBlocksRun.setOffice(office);
        changedBlocksRun.setTextVersion(textVersion);
        changedBlocksRun.setCheckType(CheckType.TYPOGRAPHY);
        changedBlocksRun.setScope(RunScope.CHANGED_BLOCKS);
        changedBlocksRun.setBlockIds("[\"b_p1a0000002\"]");
        changedBlocksRun = dataManager.save(changedBlocksRun);

        fullScopeRun = dataManager.create(CheckRun.class);
        fullScopeRun.setArticle(article);
        fullScopeRun.setOffice(office);
        fullScopeRun.setTextVersion(textVersion);
        fullScopeRun.setCheckType(CheckType.TYPOGRAPHY);
        fullScopeRun.setScope(RunScope.FULL);
        fullScopeRun = dataManager.save(fullScopeRun);

        CheckInput input = checkInputService.build(changedBlocksRun.getId());

        assertThat(input.runId()).isEqualTo(changedBlocksRun.getId());
        assertThat(input.articleId()).isEqualTo(article.getId());
        assertThat(input.officeId()).isEqualTo(office.getId());
        assertThat(input.versionId()).isEqualTo(textVersion.getId());
        assertThat(input.versionNumber()).isEqualTo(1);
        assertThat(input.plainText()).isEqualTo(EXPECTED_EXAMPLE_PLAIN_TEXT);
        assertThat(input.blocks()).hasSize(4);
        assertThat(input.changedBlockIds()).isEqualTo(Set.of("b_p1a0000002"));
        assertThat(input.requirementsText()).isEqualTo("Use short sentences.");
        assertThat(input.sources()).isEmpty();
        assertThat(input.prompts()).isEmpty();
        assertThat(input.platform()).isNotNull();
        assertThat(input.platform().id()).isEqualTo(profile.getId());
        assertThat(input.platform().name()).isEqualTo("Test platform");

        assertThat(input.rules().typographyRules()).contains("quotes");
        assertThat(input.rules().dictionaries()).hasSize(3);
        assertThat(dictionaryTerms(input)).contains("term-sg", "Kafka", "spam");

        assertThat(input.rules().suppressedFingerprints())
                .contains("fp-office-null-finding", "fp-article-scope");
        assertThat(input.rules().suppressedFingerprints())
                .doesNotContain("fp-other-article", "fp-orphan-article");

        Map<String, TextBlock> blocksById = input.blocks().stream()
                .collect(Collectors.toMap(TextBlock::blockId, b -> b));
        String paragraphText = blocksById.get("b_p1a0000002").text();
        int start = paragraphText.indexOf("KRaft");
        var resolved = AnchorResolver.resolveByOffsets(
                new AnchorDraft.ByOffsets("b_p1a0000002", start, start + 5), blocksById);
        assertThat(resolved.quote()).isEqualTo("KRaft");

        CheckInput fullInput = checkInputService.build(fullScopeRun.getId());
        assertThat(fullInput.changedBlockIds()).isEmpty();
    }

    @Test
    void plainTextMismatchFailsFast() throws Exception {
        User admin = (User) userRepository.loadUserByUsername("admin");
        NormalizedDocument normalized = documentProcessor.normalize(loadExampleDocument());

        office = dataManager.create(EditorialOffice.class);
        office.setName("Mismatch test office");
        office.setSlug("check-input-mismatch-" + System.nanoTime());
        office = dataManager.save(office);

        membership = dataManager.create(Membership.class);
        membership.setUser(admin);
        membership.setOffice(office);
        membership.setRole(MembershipRole.AUTHOR);
        membership = dataManager.save(membership);

        article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Mismatch article");
        article.setAuthor(membership);
        article.setSource(ArticleSource.PASTE);
        article = dataManager.save(article);

        textVersion = dataManager.create(TextVersion.class);
        textVersion.setArticle(article);
        textVersion.setOffice(office);
        textVersion.setNumber(1);
        textVersion.setDocument(normalized.json());
        textVersion.setPlainText("stale plain text");
        textVersion.setHash("e".repeat(64));
        textVersion.setReason(VersionReason.MANUAL);
        textVersion.setCommittedBy(membership);
        textVersion = dataManager.save(textVersion);

        changedBlocksRun = dataManager.create(CheckRun.class);
        changedBlocksRun.setArticle(article);
        changedBlocksRun.setOffice(office);
        changedBlocksRun.setTextVersion(textVersion);
        changedBlocksRun.setCheckType(CheckType.TYPOGRAPHY);
        changedBlocksRun.setScope(RunScope.FULL);
        changedBlocksRun = dataManager.save(changedBlocksRun);

        assertThatThrownBy(() -> checkInputService.build(changedBlocksRun.getId()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("plainText mismatch");
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.prepareOfficeTeardown(dataManager, List.of(office));
        removeFresh(fullScopeRun);
        removeFresh(changedBlocksRun);
        removeFresh(orphanArticleMemory);
        removeFresh(otherArticleMemory);
        removeFresh(articleMemory);
        removeFresh(officeMemoryNullFinding);
        removeFresh(findingOnOtherArticle);
        removeFresh(findingOnArticle);
        removeFresh(officeSettings);
        removeFresh(textVersion);
        clearCurrentVersion(article);
        clearCurrentVersion(otherArticle);
        removeFresh(otherArticle);
        removeFresh(article);
        removeFresh(profile);
        removeFresh(membership);
        removeFresh(office);
    }

    private Dictionary dictionary(DictionaryKind kind, String name) {
        Dictionary dictionary = dataManager.create(Dictionary.class);
        dictionary.setOffice(office);
        dictionary.setKind(kind);
        dictionary.setName(name);
        return dataManager.save(dictionary);
    }

    private void dictionaryEntry(Dictionary dictionary, String term, String preferred) {
        DictionaryEntry entry = dataManager.create(DictionaryEntry.class);
        entry.setOffice(office);
        entry.setDictionary(dictionary);
        entry.setTerm(term);
        entry.setPreferred(preferred);
        dataManager.save(entry);
    }

    private Finding finding(Article targetArticle, String fingerprint) {
        Finding finding = dataManager.create(Finding.class);
        finding.setArticle(targetArticle);
        finding.setOffice(office);
        finding.setType(FindingType.COMMENT);
        finding.setSeverity(FindingSeverity.ADVISORY);
        finding.setTitle("Finding");
        finding.setStatus(FindingStatus.OPEN);
        finding.setFingerprint(fingerprint);
        return dataManager.save(finding);
    }

    private EditorialMemory memory(
            String fingerprint, MemoryScope scope, MemoryDecision decision, Finding sourceFinding) {
        EditorialMemory memory = dataManager.create(EditorialMemory.class);
        memory.setOffice(office);
        memory.setFingerprint(fingerprint);
        memory.setCheckType(CheckType.STYLE);
        memory.setScope(scope);
        memory.setDecision(decision != null ? decision : MemoryDecision.DO_NOT_SHOW);
        memory.setCreatedByMembership(membership);
        memory.setSourceFinding(sourceFinding);
        return memory;
    }

    private static Set<String> dictionaryTerms(CheckInput input) {
        return input.rules().dictionaries().stream()
                .flatMap(d -> d.entries().stream())
                .map(e -> e.term())
                .collect(Collectors.toSet());
    }

    private void clearCurrentVersion(Article target) {
        if (target == null) {
            return;
        }
        dataManager.load(Article.class).id(target.getId()).optional().ifPresent(reloaded -> {
            if (reloaded.getCurrentVersion() != null) {
                reloaded.setCurrentVersion(null);
                dataManager.save(reloaded);
            }
        });
    }

    private void removeFresh(Object entity) {
        if (!(entity instanceof com.digitilius.editoriallab.entity.BasicEntity basic) || basic.getId() == null) {
            return;
        }
        dataManager.load(entity.getClass()).id(basic.getId()).optional().ifPresent(loaded ->
                dataManager.save(new SaveContext()
                        .removing(loaded)
                        .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
    }

    private String loadExampleDocument() throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/documents/document-example.json")) {
            assertThat(in).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}