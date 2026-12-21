// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.llm;

import static org.assertj.core.api.Assertions.assertThat;

import com.digitilius.editoriallab.checks.engine.BlockResultValidator;
import com.digitilius.editoriallab.checks.model.AnchorDraft;
import com.digitilius.editoriallab.checks.model.BlockResult;
import com.digitilius.editoriallab.checks.model.CheckInput;
import com.digitilius.editoriallab.checks.model.FindingDraft;
import com.digitilius.editoriallab.checks.model.TextBlock;
import com.digitilius.editoriallab.checks.support.LlmCheckInputs;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingType;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class Step410LlmFindingDraftSupportTest {

    private static final String BLOCK = "b_p1";
    private static final String TEXT = "В версии 3.7 появился KRaft.";
    private static final String DESCRIPTOR = "style.stamps";

    private final BlockResultValidator validator = new BlockResultValidator();

    @Test
    void unknownBlockIdIncrementsDropCounter() {
        var drops = new LlmFindingDraftSupport.DropCounter();
        var byId = LlmFindingDraftSupport.indexBlocks(List.of(new TextBlock(BLOCK, "paragraph", TEXT)));
        assertThat(LlmFindingDraftSupport.tryQuoteAnchor("missing", "x", byId, drops)).isEmpty();
        assertThat(drops.count()).isEqualTo(1);
    }

    @Test
    void blankQuoteDrops() {
        var drops = new LlmFindingDraftSupport.DropCounter();
        var byId = LlmFindingDraftSupport.indexBlocks(List.of(new TextBlock(BLOCK, "paragraph", TEXT)));
        assertThat(LlmFindingDraftSupport.tryQuoteAnchor(BLOCK, "  ", byId, drops)).isEmpty();
        assertThat(drops.count()).isEqualTo(1);
    }

    @Test
    void quoteNotInTextStillBuildsDraft() {
        var drops = new LlmFindingDraftSupport.DropCounter();
        var byId = LlmFindingDraftSupport.indexBlocks(List.of(new TextBlock(BLOCK, "paragraph", TEXT)));
        var item = new StyleStampItem(BLOCK, "missing text", "expl", null);
        FindingDraft draft = LlmFindingDraftSupport.styleStampItemToFinding(item, DESCRIPTOR, byId, drops)
                .orElseThrow();
        assertThat(draft.anchors().getFirst()).isInstanceOf(AnchorDraft.ByQuote.class);
        var output = validator.validate(new BlockResult(List.of(draft), null, null), minimalInput());
        assertThat(output.findings()).hasSize(1);
        assertThat(output.findings().getFirst().placeNotFound()).isTrue();
    }

    @Test
    void validQuoteResolvesAfterValidator() {
        var drops = new LlmFindingDraftSupport.DropCounter();
        var byId = LlmFindingDraftSupport.indexBlocks(List.of(new TextBlock(BLOCK, "paragraph", TEXT)));
        var item = new StyleStampItem(BLOCK, "KRaft", "expl", "Craft");
        FindingDraft draft = LlmFindingDraftSupport.styleStampItemToFinding(item, DESCRIPTOR, byId, drops)
                .orElseThrow();
        var output = validator.validate(new BlockResult(List.of(draft), null, null), minimalInput());
        assertThat(output.findings().getFirst().placeNotFound()).isFalse();
        assertThat(output.findings().getFirst().anchors()).hasSize(1);
    }

    @Test
    void styleStampItemBuildsAdvisoryStyleFinding() {
        var drops = new LlmFindingDraftSupport.DropCounter();
        var byId = LlmFindingDraftSupport.indexBlocks(List.of(new TextBlock(BLOCK, "paragraph", TEXT)));
        var item = new StyleStampItem(BLOCK, "KRaft", "because", "Craft");
        FindingDraft draft = LlmFindingDraftSupport.styleStampItemToFinding(item, DESCRIPTOR, byId, drops)
                .orElseThrow();
        assertThat(draft.type()).isEqualTo(FindingType.STYLE);
        assertThat(draft.severity()).isEqualTo(FindingSeverity.ADVISORY);
        assertThat(draft.title()).isEqualTo("Стилистический штамп");
        assertThat(draft.suggestion()).isNotNull();
        assertThat(draft.fingerprint()).startsWith(DESCRIPTOR + "|stamp|");
    }

    @Test
    void normalizationStableAcrossTypographyVariants() {
        String a = LlmFingerprint.build(DESCRIPTOR, "stamp", "hello\u00A0world");
        String b = LlmFingerprint.build(DESCRIPTOR, "stamp", "hello world");
        String c = LlmFingerprint.build(DESCRIPTOR, "stamp", "«test»");
        String d = LlmFingerprint.build(DESCRIPTOR, "stamp", "\"test\"");
        assertThat(a).isEqualTo(b);
        assertThat(c).isEqualTo(d);
    }

    @Test
    void longQuoteUsesSha256Suffix() {
        String longQuote = "x".repeat(300);
        String fp = LlmFingerprint.build(DESCRIPTOR, "stamp", longQuote);
        assertThat(fp).startsWith(DESCRIPTOR + "|stamp|sha256:");
        assertThat(fp.length()).isLessThanOrEqualTo(LlmFingerprint.MAX_LENGTH + 20);
    }

    @Test
    void kindAndQuoteAffectHash() {
        String base = "word";
        String fp1 = LlmFingerprint.build(DESCRIPTOR, "stamp", base);
        String fp2 = LlmFingerprint.build(DESCRIPTOR, "other", base);
        String fp3 = LlmFingerprint.build(DESCRIPTOR, "stamp", base + "!");
        assertThat(fp1).isNotEqualTo(fp2);
        assertThat(fp1).isNotEqualTo(fp3);
    }

    @Test
    void dropCounterMergeIntoMetrics() {
        var drops = new LlmFindingDraftSupport.DropCounter();
        drops.drop();
        drops.drop();
        Map<String, Number> metrics = new LinkedHashMap<>();
        drops.mergeInto(metrics);
        assertThat(metrics.get("droppedFindings")).isEqualTo(2);
    }

    private static CheckInput minimalInput() {
        return LlmCheckInputs.minimalBlocks(BLOCK, TEXT);
    }
}