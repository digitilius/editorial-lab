// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.chat;

import com.digitilius.editoriallab.api.generated.model.ProposedChange;
import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.document.NormalizedDocument;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;

import java.io.InputStream;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
class ChatProposalServiceTest {

    private static final String PARAGRAPH_ID = "b_p1a0000002";

    @Autowired
    ChatProposalService chatProposalService;

    @Autowired
    DocumentProcessor documentProcessor;

    @Autowired
    ObjectMapper objectMapper;

    @Test
    void exactQuoteResolvesWithOffsetsFromExampleDocument() throws Exception {
        Article article = articleWithExampleDraft(null);
        Optional<ProposedChange> proposal = chatProposalService.buildProposedChange(
                article,
                new ChatProposalService.RawChange(PARAGRAPH_ID, "KRaft", "KRaft replacement"),
                List.of(PARAGRAPH_ID),
                true);
        assertThat(proposal).isPresent();
        var anchor = proposal.get().getAnchors().getFirst();
        assertThat(anchor.getBlockId()).isEqualTo(PARAGRAPH_ID);
        assertThat(anchor.getQuote()).isEqualTo("KRaft");
        assertThat(anchor.getStatus().getValue()).isEqualTo("exact");
        assertThat(anchor.getStart()).isGreaterThanOrEqualTo(0);
        assertThat(anchor.getEnd()).isGreaterThan(anchor.getStart());
        assertThat(proposal.get().getReplacement()).isNotEmpty();
    }

    @Test
    void unknownBlockIdDropsProposal() throws Exception {
        Article article = articleWithExampleDraft(null);
        Optional<ProposedChange> proposal = chatProposalService.buildProposedChange(
                article,
                new ChatProposalService.RawChange("b_missing000", "text", "x"),
                List.of("b_missing000"),
                true);
        assertThat(proposal).isEmpty();
    }

    @Test
    void quoteNotInBlockDropsProposal() throws Exception {
        Article article = articleWithExampleDraft(null);
        Optional<ProposedChange> proposal = chatProposalService.buildProposedChange(
                article,
                new ChatProposalService.RawChange(PARAGRAPH_ID, "missing", "x"),
                List.of(PARAGRAPH_ID),
                true);
        assertThat(proposal).isEmpty();
    }

    @Test
    void emptyReplacementUsesMinimalDocument() throws Exception {
        Article article = articleWithExampleDraft(null);
        Optional<ProposedChange> proposal = chatProposalService.buildProposedChange(
                article,
                new ChatProposalService.RawChange(PARAGRAPH_ID, "KRaft", ""),
                List.of(PARAGRAPH_ID),
                true);
        assertThat(proposal).isPresent();
        assertThat(proposal.get().getReplacement().get("type")).isEqualTo("doc");
    }

    @Test
    void versionIdUsesCurrentVersionWhenPresent() throws Exception {
        UUID versionId = UUID.randomUUID();
        Article article = articleWithExampleDraft(versionId);
        Optional<ProposedChange> proposal = chatProposalService.buildProposedChange(
                article,
                new ChatProposalService.RawChange(PARAGRAPH_ID, "KRaft", "text"),
                List.of(PARAGRAPH_ID),
                true);
        assertThat(proposal).isPresent();
        assertThat(proposal.get().getAnchors().getFirst().getVersionId()).isEqualTo(versionId);
    }

    @Test
    void versionIdFallsBackToArticleIdWithoutCommittedVersion() throws Exception {
        Article article = articleWithExampleDraft(null);
        Optional<ProposedChange> proposal = chatProposalService.buildProposedChange(
                article,
                new ChatProposalService.RawChange(PARAGRAPH_ID, "KRaft", "text"),
                List.of(PARAGRAPH_ID),
                true);
        assertThat(proposal).isPresent();
        assertThat(proposal.get().getAnchors().getFirst().getVersionId()).isEqualTo(article.getId());
    }

    private Article articleWithExampleDraft(UUID currentVersionId) throws Exception {
        String json;
        try (InputStream in = getClass().getResourceAsStream("/documents/document-example.json")) {
            assertThat(in).isNotNull();
            json = documentProcessor.normalize(objectMapper.readTree(in)).json();
        }
        Article article = new Article();
        UUID articleId = UUID.randomUUID();
        article.setId(articleId);
        article.setWorkingDraft(json);
        if (currentVersionId != null) {
            TextVersion version = new TextVersion();
            version.setId(currentVersionId);
            article.setCurrentVersion(version);
        }
        return article;
    }
}