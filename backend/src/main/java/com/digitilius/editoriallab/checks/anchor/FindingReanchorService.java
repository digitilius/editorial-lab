// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.anchor;

import com.digitilius.editoriallab.checks.input.CheckInputService;
import com.digitilius.editoriallab.document.DocumentTextIndex;
import com.digitilius.editoriallab.entity.Anchor;
import com.digitilius.editoriallab.entity.AnchorStatus;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.FindingStatus;
import com.digitilius.editoriallab.entity.TextVersion;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service("editlab_FindingReanchorService")
public class FindingReanchorService {

    private final DataManager dataManager;
    private final CheckInputService checkInputService;

    public FindingReanchorService(DataManager dataManager, CheckInputService checkInputService) {
        this.dataManager = dataManager;
        this.checkInputService = checkInputService;
    }

    @Transactional
    public ReanchorBatchResult reanchorOnCommit(Article article, TextVersion previousVersion, TextVersion newVersion) {
        List<Anchor> priorAnchors = dataManager.load(Anchor.class)
                .query(
                        "select a from editlab_Anchor a join fetch a.finding where a.textVersion.id = :versionId"
                                + " order by a.id")
                .parameter("versionId", previousVersion.getId())
                .list();

        if (priorAnchors.isEmpty()) {
            return new ReanchorBatchResult(List.of(), List.of());
        }

        DocumentTextIndex previousIndex = checkInputService.indexTextVersion(previousVersion);
        DocumentTextIndex newIndex = checkInputService.indexTextVersion(newVersion);

        Map<Finding, List<Anchor>> byFinding = new LinkedHashMap<>();
        for (Anchor prior : priorAnchors) {
            byFinding.computeIfAbsent(prior.getFinding(), ignored -> new ArrayList<>()).add(prior);
        }

        List<Anchor> newAnchors = new ArrayList<>();
        List<Finding> updatedFindings = new ArrayList<>();
        Set<String> newBlockIds = newIndex.blocksById().keySet();

        for (Map.Entry<Finding, List<Anchor>> entry : byFinding.entrySet()) {
            Finding finding = entry.getKey();
            List<Anchor> priors = entry.getValue();
            List<ReanchoredAnchor> results = new ArrayList<>(priors.size());
            for (Anchor priorRow : priors) {
                PriorAnchor prior = PriorAnchor.from(priorRow);
                results.add(AnchorReanchorer.reanchor(prior, previousIndex, newIndex));
                newAnchors.add(toAnchorEntity(finding, newVersion, results.getLast()));
            }
            if (finding.getStatus() != null && finding.getStatus().isOpen()) {
                applyOpenFindingUpdates(finding, priors, results, newBlockIds, updatedFindings);
            }
        }

        SaveContext ctx = new SaveContext();
        newAnchors.forEach(ctx::saving);
        updatedFindings.forEach(ctx::saving);
        dataManager.save(ctx);
        return new ReanchorBatchResult(newAnchors, updatedFindings);
    }

    private static void applyOpenFindingUpdates(
            Finding finding,
            List<Anchor> priors,
            List<ReanchoredAnchor> results,
            Set<String> newBlockIds,
            List<Finding> updatedFindings) {
        boolean anyLost = results.stream().anyMatch(r -> r.status() == AnchorStatus.LOST);
        if (!anyLost) {
            return;
        }
        boolean allLost = results.stream().allMatch(r -> r.status() == AnchorStatus.LOST);
        Set<String> priorBlockIds =
                priors.stream().map(Anchor::getBlockId).collect(Collectors.toSet());
        boolean allBlocksDeleted = priorBlockIds.stream().noneMatch(newBlockIds::contains);

        if (allLost && allBlocksDeleted) {
            finding.setStatus(FindingStatus.OUTDATED);
            finding.setNeedsRecheck(false);
            updatedFindings.add(finding);
        } else {
            finding.setNeedsRecheck(true);
            updatedFindings.add(finding);
        }
    }

    private Anchor toAnchorEntity(Finding finding, TextVersion textVersion, ReanchoredAnchor reanchored) {
        var fields = reanchored.anchor();
        Anchor anchor = dataManager.create(Anchor.class);
        anchor.setFinding(finding);
        anchor.setOffice(finding.getOffice());
        anchor.setTextVersion(textVersion);
        anchor.setBlockId(fields.blockId());
        anchor.setStartOffset(fields.startOffset());
        anchor.setEndOffset(fields.endOffset());
        anchor.setQuote(fields.quote());
        anchor.setPrefix(fields.prefix());
        anchor.setSuffix(fields.suffix());
        anchor.setStatus(reanchored.status());
        return anchor;
    }
}