// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.engine;

import com.digitilius.editoriallab.checks.anchor.ResolvedAnchor;
import com.digitilius.editoriallab.checks.model.SourceRefDraft;
import com.digitilius.editoriallab.checks.model.Suggestion;
import com.digitilius.editoriallab.entity.Anchor;
import com.digitilius.editoriallab.entity.AnchorStatus;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.FindingStatus;
import com.digitilius.editoriallab.entity.Source;
import com.digitilius.editoriallab.entity.TextVersion;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.TimeSource;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component("editlab_FindingWriter")
public class FindingWriter {

    private final DataManager dataManager;
    private final ObjectMapper objectMapper;
    private final TimeSource timeSource;

    public FindingWriter(DataManager dataManager, ObjectMapper objectMapper, TimeSource timeSource) {
        this.dataManager = dataManager;
        this.objectMapper = objectMapper;
        this.timeSource = timeSource;
    }

    public void deleteFindingsByIds(List<UUID> findingIds) {
        if (findingIds.isEmpty()) {
            return;
        }
        List<Finding> findings = dataManager.load(Finding.class)
                .query("select f from editlab_Finding f where f.id in :ids")
                .parameter("ids", findingIds)
                .list();
        if (findings.isEmpty()) {
            return;
        }
        List<UUID> ids = findings.stream().map(Finding::getId).toList();

        List<Source> sources = dataManager.load(Source.class)
                .query("select s from editlab_Source s where s.finding.id in :ids")
                .parameter("ids", ids)
                .list();
        List<Anchor> anchors = dataManager.load(Anchor.class)
                .query("select a from editlab_Anchor a where a.finding.id in :ids")
                .parameter("ids", ids)
                .list();

        SaveContext ctx = new SaveContext();
        sources.forEach(ctx::removing);
        anchors.forEach(ctx::removing);
        findings.forEach(ctx::removing);
        dataManager.save(ctx);
    }

    public List<UUID> persistFindings(
            CheckRun run, TextVersion textVersion, List<BlockResultValidator.ValidatedFinding> findings) {
        Article article = run.getArticle();
        EditorialOffice office = run.getOffice();
        List<Finding> savedFindings = new ArrayList<>(findings.size());
        SaveContext ctx = new SaveContext();
        for (BlockResultValidator.ValidatedFinding validated : findings) {
            Finding finding = mapFinding(validated, run, article, office);
            ctx.saving(finding);
            savedFindings.add(finding);
            for (ResolvedAnchor anchorDraft : validated.anchors()) {
                Anchor anchor = dataManager.create(Anchor.class);
                anchor.setFinding(finding);
                anchor.setOffice(office);
                anchor.setTextVersion(textVersion);
                anchor.setBlockId(anchorDraft.blockId());
                anchor.setStartOffset(anchorDraft.startOffset());
                anchor.setEndOffset(anchorDraft.endOffset());
                anchor.setQuote(anchorDraft.quote());
                anchor.setPrefix(anchorDraft.prefix());
                anchor.setSuffix(anchorDraft.suffix());
                anchor.setStatus(AnchorStatus.EXACT);
                ctx.saving(anchor);
            }
            for (SourceRefDraft sourceDraft : validated.draft().sources()) {
                Source source = dataManager.create(Source.class);
                source.setFinding(finding);
                source.setOffice(office);
                source.setKind(sourceDraft.kind());
                source.setUrl(sourceDraft.url());
                source.setTitle(sourceDraft.title());
                source.setSnippet(sourceDraft.snippet());
                source.setRetrievedAt(timeSource.now().toOffsetDateTime());
                source.setSourceDocumentId(sourceDraft.sourceDocumentId());
                ctx.saving(source);
            }
        }
        dataManager.save(ctx);
        return savedFindings.stream().map(Finding::getId).toList();
    }

    private Finding mapFinding(
            BlockResultValidator.ValidatedFinding validated,
            CheckRun run,
            Article article,
            EditorialOffice office) {
        var draft = validated.draft();
        Finding finding = dataManager.create(Finding.class);
        finding.setArticle(article);
        finding.setOffice(office);
        finding.setRun(run);
        finding.setType(draft.type());
        finding.setSeverity(draft.severity());
        finding.setTitle(draft.title());
        finding.setExplanation(draft.explanation());
        finding.setAutoFix(draft.autoFix());
        finding.setFingerprint(draft.fingerprint());
        finding.setClaimStatus(draft.claimStatus());
        finding.setRequirementQuote(draft.requirementQuote());
        finding.setPlaceNotFound(validated.placeNotFound());
        finding.setStatus(FindingStatus.OPEN);
        finding.setSuggestion(serializeSuggestion(draft.suggestion()));
        finding.setCreatedByMembership(null);
        if (draft.glossaryEntryId() != null) {
            finding.setGlossaryEntry(dataManager.getReference(
                    com.digitilius.editoriallab.entity.DictionaryEntry.class, draft.glossaryEntryId()));
        }
        return finding;
    }

    private String serializeSuggestion(Suggestion suggestion) {
        if (suggestion == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(suggestion);
        } catch (JacksonException e) {
            throw new IllegalStateException("Failed to serialize suggestion", e);
        }
    }
}