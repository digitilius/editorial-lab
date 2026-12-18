// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.engine;

import com.digitilius.editoriallab.checks.anchor.AnchorBoundsException;
import com.digitilius.editoriallab.checks.anchor.AnchorResolver;
import com.digitilius.editoriallab.checks.anchor.ResolvedAnchor;
import com.digitilius.editoriallab.checks.model.AnchorDraft;
import com.digitilius.editoriallab.checks.model.BlockResult;
import com.digitilius.editoriallab.checks.model.CheckInput;
import com.digitilius.editoriallab.checks.model.FindingDraft;
import com.digitilius.editoriallab.checks.model.SourceRefDraft;
import com.digitilius.editoriallab.checks.model.TextBlock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component("editlab_BlockResultValidator")
public class BlockResultValidator {

    public record ValidatedFinding(
            FindingDraft draft, List<ResolvedAnchor> anchors, boolean placeNotFound) {}

    public record ValidatedBlockOutput(
            List<ValidatedFinding> findings,
            Map<String, Number> metrics,
            Map<String, Object> blockReport) {}

    public ValidatedBlockOutput validate(BlockResult result, CheckInput input) {
        Map<String, TextBlock> blocksById = new HashMap<>();
        for (TextBlock block : input.blocks()) {
            blocksById.put(block.blockId(), block);
        }

        int droppedFindings = 0;
        int suppressedFindings = 0;
        List<ValidatedFinding> validated = new ArrayList<>();

        for (FindingDraft draft : result.findings()) {
            if (!isDraftValid(draft)) {
                droppedFindings++;
                continue;
            }
            if (input.rules().suppressedFingerprints().contains(draft.fingerprint())) {
                suppressedFindings++;
                continue;
            }
            if (!sourcesValid(draft.sources())) {
                droppedFindings++;
                continue;
            }

            AnchorResolution resolution = resolveAnchors(draft, blocksById);
            if (resolution.dropFinding()) {
                droppedFindings++;
                continue;
            }
            validated.add(new ValidatedFinding(draft, resolution.anchors(), resolution.placeNotFound()));
        }

        Map<String, Number> metrics = new LinkedHashMap<>();
        if (result.metrics() != null) {
            metrics.putAll(result.metrics());
        }
        if (droppedFindings > 0) {
            metrics.put("droppedFindings", droppedFindings);
        }
        if (suppressedFindings > 0) {
            metrics.put("suppressedFindings", suppressedFindings);
        }

        return new ValidatedBlockOutput(
                List.copyOf(validated),
                Map.copyOf(metrics),
                result.report() == null ? Map.of() : result.report());
    }

    private static boolean isDraftValid(FindingDraft draft) {
        if (draft.type() == null || draft.severity() == null) {
            return false;
        }
        String title = draft.title();
        return title != null && !title.isBlank();
    }

    private static boolean sourcesValid(List<SourceRefDraft> sources) {
        for (SourceRefDraft source : sources) {
            if (source.kind() == null) {
                return false;
            }
        }
        return true;
    }

    private record AnchorResolution(List<ResolvedAnchor> anchors, boolean placeNotFound, boolean dropFinding) {}

    private static AnchorResolution resolveAnchors(FindingDraft draft, Map<String, TextBlock> blocksById) {
        if (draft.anchors().isEmpty()) {
            return new AnchorResolution(List.of(), false, false);
        }
        List<ResolvedAnchor> resolved = new ArrayList<>();
        for (AnchorDraft anchor : draft.anchors()) {
            if (anchor instanceof AnchorDraft.ByOffsets offsets) {
                try {
                    resolved.add(AnchorResolver.resolveByOffsets(offsets, blocksById));
                } catch (AnchorBoundsException e) {
                    return new AnchorResolution(List.of(), false, true);
                }
            } else if (anchor instanceof AnchorDraft.ByQuote quote) {
                var match = AnchorResolver.resolveByQuoteExact(quote, blocksById);
                if (match.isEmpty()) {
                    return new AnchorResolution(List.of(), true, false);
                }
                resolved.add(match.get());
            }
        }
        return new AnchorResolution(List.copyOf(resolved), false, false);
    }
}