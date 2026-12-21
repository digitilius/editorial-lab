// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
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
public class Step32FindingEntitiesTest {

    private static final String SAMPLE_DOCUMENT = "{\"schemaVersion\":1}";
    private static final String SAMPLE_HASH = "b".repeat(64);
    private static final String BLOCK_A = "b_0123456789";
    private static final String BLOCK_B = "b_9876543210";

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    EditorialOffice office;
    Membership membership;
    Article article;
    TextVersion textVersion;
    CheckRun checkRun;
    Finding machineFinding;
    Finding humanFinding;
    Anchor anchorOne;
    Anchor anchorTwo;
    Source source;
    Source articleSource;

    @Test
    void savesAndLoadsFindingsAnchorsAndSources() {
        User admin = (User) userRepository.loadUserByUsername("admin");

        office = dataManager.create(EditorialOffice.class);
        office.setName("Finding entities test office");
        office.setSlug("finding-entities-test-" + System.nanoTime());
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
        textVersion.setPlainText("plain text for anchors");
        textVersion.setHash(SAMPLE_HASH);
        textVersion.setReason(VersionReason.MANUAL);
        textVersion.setCommittedBy(membership);
        textVersion = dataManager.save(textVersion);

        checkRun = dataManager.create(CheckRun.class);
        checkRun.setArticle(article);
        checkRun.setOffice(article.getOffice());
        checkRun.setTextVersion(textVersion);
        checkRun.setCheckType(CheckType.FACTS);
        checkRun.setScope(RunScope.FULL);
        checkRun.setStatus(CheckRunStatus.DONE);
        checkRun = dataManager.save(checkRun);

        String suggestionJson = "{\"replace\":\"fixed\"}";

        machineFinding = dataManager.create(Finding.class);
        machineFinding.setArticle(article);
        machineFinding.setOffice(article.getOffice());
        machineFinding.setRun(checkRun);
        machineFinding.setType(FindingType.FACT);
        machineFinding.setSeverity(FindingSeverity.MANDATORY);
        machineFinding.setTitle("Machine fact finding");
        machineFinding.setExplanation("Whole-document fact issue");
        machineFinding.setSuggestion(suggestionJson);
        machineFinding.setAutoFix(true);
        machineFinding.setStatus(FindingStatus.OPEN);
        machineFinding.setFactVerdict(FactVerdict.DISPUTED);
        machineFinding.setClaimStatus(ClaimStatus.UNVERIFIED);
        machineFinding.setFingerprint("fp-machine-1");
        machineFinding.setPlaceNotFound(true);
        machineFinding.setNeedsRecheck(false);
        machineFinding.setCreatedByMembership(null);
        machineFinding = dataManager.save(machineFinding);

        humanFinding = dataManager.create(Finding.class);
        humanFinding.setArticle(article);
        humanFinding.setOffice(article.getOffice());
        humanFinding.setRun(null);
        humanFinding.setType(FindingType.COMMENT);
        humanFinding.setSeverity(FindingSeverity.ADVISORY);
        humanFinding.setTitle("Human comment");
        humanFinding.setExplanation("Editor note");
        humanFinding.setStatus(FindingStatus.IN_PROGRESS);
        humanFinding.setCreatedByMembership(membership);
        humanFinding = dataManager.save(humanFinding);

        anchorOne = dataManager.create(Anchor.class);
        anchorOne.setFinding(humanFinding);
        anchorOne.setOffice(humanFinding.getOffice());
        anchorOne.setTextVersion(textVersion);
        anchorOne.setBlockId(BLOCK_A);
        anchorOne.setStartOffset(0);
        anchorOne.setEndOffset(5);
        anchorOne.setQuote("plain");
        anchorOne.setPrefix("<<");
        anchorOne.setSuffix(">>");
        anchorOne.setStatus(AnchorStatus.EXACT);
        anchorOne = dataManager.save(anchorOne);

        anchorTwo = dataManager.create(Anchor.class);
        anchorTwo.setFinding(humanFinding);
        anchorTwo.setOffice(humanFinding.getOffice());
        anchorTwo.setTextVersion(textVersion);
        anchorTwo.setBlockId(BLOCK_B);
        anchorTwo.setStartOffset(10);
        anchorTwo.setEndOffset(14);
        anchorTwo.setQuote("text");
        anchorTwo.setStatus(AnchorStatus.RELOCATED);
        anchorTwo = dataManager.save(anchorTwo);

        OffsetDateTime retrievedAt = OffsetDateTime.parse("2026-02-01T12:00:00+03:00");
        source = dataManager.create(Source.class);
        source.setFinding(humanFinding);
        source.setOffice(humanFinding.getOffice());
        source.setKind(SourceKind.WEB);
        source.setUrl("https://example.com/evidence");
        source.setTitle("Evidence page");
        source.setSnippet("Supporting snippet text");
        source.setRetrievedAt(retrievedAt);
        source = dataManager.save(source);

        UUID articleSourceDocId = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
        articleSource = dataManager.create(Source.class);
        articleSource.setFinding(machineFinding);
        articleSource.setOffice(machineFinding.getOffice());
        articleSource.setKind(SourceKind.ARTICLE);
        articleSource.setSourceDocumentId(articleSourceDocId);
        articleSource.setTitle("Linked article source");
        articleSource.setSnippet("Snippet from source document");
        articleSource = dataManager.save(articleSource);

        Finding loadedMachine =
                dataManager.load(Finding.class).id(machineFinding.getId()).one();
        Finding loadedHuman = dataManager.load(Finding.class).id(humanFinding.getId()).one();
        Anchor loadedAnchorOne = dataManager.load(Anchor.class).id(anchorOne.getId()).one();
        Anchor loadedAnchorTwo = dataManager.load(Anchor.class).id(anchorTwo.getId()).one();
        Source loadedSource = dataManager.load(Source.class).id(source.getId()).one();

        assertThat(loadedMachine.getOffice().getId()).isEqualTo(article.getOffice().getId());
        assertThat(loadedMachine.getRun().getId()).isEqualTo(checkRun.getId());
        assertThat(loadedMachine.getType()).isEqualTo(FindingType.FACT);
        assertThat(loadedMachine.getSeverity()).isEqualTo(FindingSeverity.MANDATORY);
        assertThat(loadedMachine.getTitle()).isEqualTo("Machine fact finding");
        assertThat(loadedMachine.getExplanation()).isEqualTo("Whole-document fact issue");
        assertThat(loadedMachine.getSuggestion()).isEqualTo(suggestionJson);
        assertThat(loadedMachine.getAutoFix()).isTrue();
        assertThat(loadedMachine.getStatus()).isEqualTo(FindingStatus.OPEN);
        assertThat(loadedMachine.getFactVerdict()).isEqualTo(FactVerdict.DISPUTED);
        assertThat(loadedMachine.getClaimStatus()).isEqualTo(ClaimStatus.UNVERIFIED);
        assertThat(loadedMachine.getFingerprint()).isEqualTo("fp-machine-1");
        assertThat(loadedMachine.getPlaceNotFound()).isTrue();
        assertThat(loadedMachine.getNeedsRecheck()).isFalse();
        assertThat(loadedMachine.getCreatedByMembership()).isNull();

        assertThat(loadedHuman.getRun()).isNull();
        assertThat(loadedHuman.getCreatedByMembership().getId()).isEqualTo(membership.getId());
        assertThat(loadedHuman.getOffice().getId()).isEqualTo(article.getOffice().getId());
        assertThat(loadedHuman.getType()).isEqualTo(FindingType.COMMENT);
        assertThat(loadedHuman.getStatus()).isEqualTo(FindingStatus.IN_PROGRESS);

        assertThat(loadedAnchorOne.getOffice().getId()).isEqualTo(humanFinding.getOffice().getId());
        assertThat(loadedAnchorOne.getTextVersion().getId()).isEqualTo(textVersion.getId());
        assertThat(loadedAnchorOne.getBlockId()).isEqualTo(BLOCK_A);
        assertThat(loadedAnchorOne.getStartOffset()).isZero();
        assertThat(loadedAnchorOne.getEndOffset()).isEqualTo(5);
        assertThat(loadedAnchorOne.getPrefix()).isEqualTo("<<");
        assertThat(loadedAnchorOne.getStatus()).isEqualTo(AnchorStatus.EXACT);

        assertThat(loadedAnchorTwo.getBlockId()).isEqualTo(BLOCK_B);
        assertThat(loadedAnchorTwo.getStartOffset()).isEqualTo(10);
        assertThat(loadedAnchorTwo.getStatus()).isEqualTo(AnchorStatus.RELOCATED);

        assertThat(loadedSource.getOffice().getId()).isEqualTo(humanFinding.getOffice().getId());
        assertThat(loadedSource.getKind()).isEqualTo(SourceKind.WEB);
        assertThat(loadedSource.getUrl()).isEqualTo("https://example.com/evidence");
        assertThat(loadedSource.getTitle()).isEqualTo("Evidence page");
        assertThat(loadedSource.getSnippet()).isEqualTo("Supporting snippet text");
        assertThat(loadedSource.getRetrievedAt()).isEqualTo(retrievedAt);
        Source loadedArticleSource = dataManager.load(Source.class).id(articleSource.getId()).one();
        assertThat(loadedArticleSource.getKind()).isEqualTo(SourceKind.ARTICLE);
        assertThat(loadedArticleSource.getSourceDocumentId()).isEqualTo(articleSourceDocId);
        assertThat(loadedArticleSource.getUrl()).isNull();

        assertThat(FindingType.fromId("requirement")).isEqualTo(FindingType.REQUIREMENT);
        assertThat(FindingStatus.fromId(40)).isEqualTo(FindingStatus.REJECTED);
        assertThat(AnchorStatus.fromId(20)).isEqualTo(AnchorStatus.RELOCATED);
        assertThat(FactVerdict.fromId(40)).isEqualTo(FactVerdict.CONFIRMED);
        assertThat(ClaimStatus.fromId(40)).isEqualTo(ClaimStatus.CONFIRMED_SOURCE);
        assertThat(SourceKind.fromId("registry")).isEqualTo(SourceKind.REGISTRY);
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.deleteForOffices(dataManager, List.of(office));
        removeFresh(articleSource);
        removeFresh(source);
        removeFresh(anchorTwo);
        removeFresh(anchorOne);
        removeFresh(humanFinding);
        removeFresh(machineFinding);
        removeFresh(checkRun);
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