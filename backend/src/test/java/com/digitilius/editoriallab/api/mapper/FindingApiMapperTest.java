// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.mapper;

import com.digitilius.editoriallab.api.generated.model.ClaimStatus;
import com.digitilius.editoriallab.api.generated.model.FindingSeverity;
import com.digitilius.editoriallab.api.generated.model.FindingStatus;
import com.digitilius.editoriallab.api.generated.model.FindingSuggestion;
import com.digitilius.editoriallab.api.generated.model.FindingType;
import com.digitilius.editoriallab.api.generated.model.SourceKind;
import com.digitilius.editoriallab.entity.Anchor;
import com.digitilius.editoriallab.entity.AnchorStatus;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.Source;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.User;
import org.junit.jupiter.api.Test;
import org.openapitools.jackson.nullable.JsonNullable;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class FindingApiMapperTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final FindingApiMapper mapper = new FindingApiMapper(new ArticleApiMapper(objectMapper), objectMapper);

    @Test
    void mapsMachineFindingWithDecisionFields() {
        UUID findingId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();

        Finding entity = new Finding();
        entity.setId(findingId);
        entity.setType(com.digitilius.editoriallab.entity.FindingType.FACT);
        entity.setSeverity(com.digitilius.editoriallab.entity.FindingSeverity.MANDATORY);
        entity.setStatus(com.digitilius.editoriallab.entity.FindingStatus.ACCEPTED);
        entity.setTitle("Title");
        entity.setExplanation("Because");
        entity.setAutoFix(true);
        entity.setSuggestion("{\"replace\":\"fixed\"}");
        entity.setClaimStatus(com.digitilius.editoriallab.entity.ClaimStatus.LIKELY_FALSE);
        entity.setRequirementQuote("must quote");
        entity.setPlaceNotFound(false);
        entity.setNeedsRecheck(true);

        CheckRun run = new CheckRun();
        run.setId(runId);
        TextVersion runVersion = new TextVersion();
        runVersion.setId(versionId);
        runVersion.setNumber(1);
        run.setTextVersion(runVersion);
        entity.setRun(run);

        Membership decidedBy = member("Decider");
        entity.setDecidedBy(decidedBy);
        entity.setDecidedAt(OffsetDateTime.parse("2026-01-02T12:00:00Z"));
        entity.setDecisionComment("ok");

        Anchor anchor = anchorOn(versionId, "b_p1a0000002", 3, 8, "quote", AnchorStatus.EXACT);

        com.digitilius.editoriallab.api.generated.model.Finding api = mapper.toFinding(
                entity, List.of(anchor), List.of());

        assertThat(api.getId()).isEqualTo(findingId);
        assertThat(api.getRunId()).isEqualTo(JsonNullable.of(runId));
        assertThat(api.getType()).isEqualTo(FindingType.FACT);
        assertThat(api.getSeverity()).isEqualTo(FindingSeverity.MANDATORY);
        assertThat(api.getStatus()).isEqualTo(FindingStatus.ACCEPTED);
        assertThat(api.getTitle()).isEqualTo("Title");
        assertThat(api.getExplanation()).isEqualTo("Because");
        assertThat(api.getSuggestion()).isEqualTo(JsonNullable.of(new FindingSuggestion("fixed")));
        assertThat(api.getAutoFix()).isTrue();
        assertThat(api.getClaimStatus()).isEqualTo(JsonNullable.of(ClaimStatus.LIKELY_FALSE));
        assertThat(api.getRequirementQuote()).isEqualTo(JsonNullable.of("must quote"));
        assertThat(api.getPlaceNotFound()).isFalse();
        assertThat(api.getNeedsRecheck()).isTrue();
        assertThat(api.getDecidedBy().get()).isNotNull();
        assertThat(api.getDecidedAt()).isEqualTo(JsonNullable.of(OffsetDateTime.parse("2026-01-02T12:00:00Z")));
        assertThat(api.getDecisionComment()).isEqualTo(JsonNullable.of("ok"));
        assertThat(api.getAnchors()).hasSize(1);
        assertThat(api.getAnchors().getFirst().getBlockId()).isEqualTo("b_p1a0000002");
    }

    @Test
    void blankSuggestionMapsToNull() {
        Finding entity = baseFinding();
        entity.setSuggestion("  ");
        com.digitilius.editoriallab.api.generated.model.Finding api =
                mapper.toFinding(entity, List.of(), List.of());
        assertThat(api.getSuggestion()).isEqualTo(JsonNullable.of(null));
    }

    @Test
    void mapsSourcesAndHumanFinding() {
        UUID docId = UUID.randomUUID();
        Finding entity = baseFinding();
        entity.setRun(null);

        Membership creator = member("Author");
        entity.setCreatedByMembership(creator);

        Source web = source(entity, com.digitilius.editoriallab.entity.SourceKind.WEB,
                "https://example.com", "Example", "snippet", null);
        Source withDoc = source(entity, com.digitilius.editoriallab.entity.SourceKind.ARTICLE,
                null, null, null, docId);

        com.digitilius.editoriallab.api.generated.model.Finding api = mapper.toFinding(
                entity, List.of(), List.of(web, withDoc));

        assertThat(api.getRunId()).isEqualTo(JsonNullable.of(null));
        assertThat(api.getCreatedBy().isPresent()).isTrue();
        assertThat(api.getSources()).hasSize(2);
        assertThat(api.getSources().get(0).getKind()).isEqualTo(SourceKind.WEB);
        assertThat(api.getSources().get(0).getUrl()).isEqualTo(JsonNullable.of(URI.create("https://example.com")));
        assertThat(api.getSources().get(1).getSourceDocumentId()).isEqualTo(JsonNullable.of(docId));
    }

    @Test
    void anchorOmitsNullPrefixSuffix() {
        UUID versionId = UUID.randomUUID();
        Anchor anchor = anchorOn(versionId, "b_p1a0000002", 0, 4, "text", AnchorStatus.RELOCATED);
        com.digitilius.editoriallab.api.generated.model.Finding api =
                mapper.toFinding(baseFinding(), List.of(anchor), List.of());
        var apiAnchor = api.getAnchors().getFirst();
        assertThat(apiAnchor.getPrefix()).isNull();
        assertThat(apiAnchor.getSuffix()).isNull();
        assertThat(apiAnchor.getStatus())
                .isEqualTo(com.digitilius.editoriallab.api.generated.model.AnchorStatus.RELOCATED);
    }

    private Finding baseFinding() {
        Finding entity = new Finding();
        entity.setId(UUID.randomUUID());
        entity.setType(com.digitilius.editoriallab.entity.FindingType.STYLE);
        entity.setSeverity(com.digitilius.editoriallab.entity.FindingSeverity.ADVISORY);
        entity.setStatus(com.digitilius.editoriallab.entity.FindingStatus.OPEN);
        entity.setTitle("T");
        entity.setAutoFix(false);
        entity.setPlaceNotFound(false);
        entity.setNeedsRecheck(false);
        return entity;
    }

    private static Membership member(String name) {
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setFirstName(name);
        Membership membership = new Membership();
        membership.setId(UUID.randomUUID());
        membership.setUser(user);
        membership.setRole(MembershipRole.AUTHOR);
        return membership;
    }

    private static Anchor anchorOn(
            UUID versionId, String blockId, int start, int end, String quote, AnchorStatus status) {
        TextVersion version = new TextVersion();
        version.setId(versionId);
        Anchor anchor = new Anchor();
        anchor.setId(UUID.randomUUID());
        anchor.setTextVersion(version);
        anchor.setBlockId(blockId);
        anchor.setStartOffset(start);
        anchor.setEndOffset(end);
        anchor.setQuote(quote);
        anchor.setStatus(status);
        return anchor;
    }

    private static Source source(
            Finding finding,
            com.digitilius.editoriallab.entity.SourceKind kind,
            String url,
            String title,
            String snippet,
            UUID sourceDocumentId) {
        Source source = new Source();
        source.setFinding(finding);
        EditorialOffice office = new EditorialOffice();
        office.setId(UUID.randomUUID());
        source.setOffice(office);
        source.setKind(kind);
        source.setUrl(url);
        source.setTitle(title);
        source.setSnippet(snippet);
        source.setSourceDocumentId(sourceDocumentId);
        return source;
    }
}