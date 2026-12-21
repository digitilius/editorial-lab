// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.style;

import com.digitilius.editoriallab.checks.anchor.AnchorResolver;
import com.digitilius.editoriallab.checks.engine.BlockResultValidator;
import com.digitilius.editoriallab.checks.model.AnchorDraft;
import com.digitilius.editoriallab.checks.model.BlockResult;
import com.digitilius.editoriallab.checks.model.CheckInput;
import com.digitilius.editoriallab.checks.model.FindingDraft;
import com.digitilius.editoriallab.checks.model.OfficeRules;
import com.digitilius.editoriallab.checks.model.TextBlock;
import com.digitilius.editoriallab.checks.spi.BlockContext;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingType;
import java.time.Clock;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.slf4j.helpers.NOPLogger;

import static org.assertj.core.api.Assertions.assertThat;

class Step318StyleLongSentencesCheckBlockTest {

    private static final StyleLongSentencesCheckBlock BLOCK = new StyleLongSentencesCheckBlock();

    @Test
    void descriptorMatchesContract() {
        assertThat(BLOCK.descriptor().id()).isEqualTo("style.long-sentences");
        assertThat(BLOCK.descriptor().autoFixCapable()).isFalse();
        assertThat(BLOCK.descriptor().version()).isEqualTo(1);
    }

    @Test
    void codeBlockSkipped() {
        String longInCode = words(25) + ". " + words(25) + ". " + words(25) + ".";
        CheckInput input = input(
                List.of(new TextBlock("c", "codeBlock", longInCode)), Set.of(), emptyRules());
        assertThat(BLOCK.run(input, testContext()).findings()).isEmpty();
    }

    @Test
    void fullScanEmitsCrossBlockSeries() {
        CheckInput input = input(threeLongBlocks(), Set.of(), emptyRules());
        BlockResult result = BLOCK.run(input, testContext());
        assertThat(result.findings()).hasSize(1);
        assertThat(result.findings().getFirst().anchors()).hasSize(3);
    }

    @Test
    void partialScanEmitsWhenMiddleBlockChanged() {
        CheckInput input = input(threeLongBlocks(), Set.of("bb"), emptyRules());
        assertThat(BLOCK.run(input, testContext()).findings()).hasSize(1);
    }

    @Test
    void partialScanOmitsRunTouchingOnlyUnchangedBlocks() {
        List<TextBlock> blocks = List.of(
                new TextBlock("changed", "paragraph", "Только правка здесь."),
                new TextBlock("b1", "paragraph", longSentence()),
                new TextBlock("b2", "paragraph", longSentence()),
                new TextBlock("b3", "paragraph", longSentence()));
        CheckInput input = input(blocks, Set.of("changed"), emptyRules());
        BlockResult result = BLOCK.run(input, testContext());
        assertThat(result.findings()).isEmpty();
    }

    @Test
    void advisoryStyleFindingFields() {
        CheckInput input = input(List.of(new TextBlock("b", "paragraph", threeLongInOneBlock())), Set.of(), emptyRules());
        FindingDraft f = BLOCK.run(input, testContext()).findings().getFirst();
        assertThat(f.type()).isEqualTo(FindingType.STYLE);
        assertThat(f.severity()).isEqualTo(FindingSeverity.ADVISORY);
        assertThat(f.suggestion()).isNull();
        assertThat(f.autoFix()).isFalse();
        assertThat(f.claimStatus()).isNull();
        assertThat(f.title()).isEqualTo("Длинные предложения подряд");
        assertThat(f.explanation()).contains("без коротких");
    }

    @Test
    void suppressedFingerprintDroppedByValidator() {
        CheckInput input = input(List.of(new TextBlock("b", "paragraph", threeLongInOneBlock())), Set.of(), emptyRules());
        BlockResult raw = BLOCK.run(input, testContext());
        assertThat(raw.findings()).isNotEmpty();
        String fingerprint = raw.findings().getFirst().fingerprint();
        OfficeRules rules = new OfficeRules(null, List.of(), Set.of(fingerprint));
        CheckInput withMemory = input(
                List.of(new TextBlock("b", "paragraph", threeLongInOneBlock())), Set.of(), rules);
        var validated = new BlockResultValidator().validate(raw, withMemory);
        assertThat(validated.findings()).isEmpty();
    }

    @Test
    void anchorsResolveByOffsets() {
        String text = threeLongInOneBlock();
        CheckInput input = input(List.of(new TextBlock("b", "paragraph", text)), Set.of(), emptyRules());
        FindingDraft finding = BLOCK.run(input, testContext()).findings().getFirst();
        Map<String, TextBlock> blocks = new HashMap<>();
        blocks.put("b", new TextBlock("b", "paragraph", text));
        AnchorDraft.ByOffsets draft = (AnchorDraft.ByOffsets) finding.anchors().getFirst();
        var resolved = AnchorResolver.resolveByOffsets(draft, blocks);
        assertThat(resolved.quote()).isEqualTo(text.substring(draft.start(), draft.end()));
    }

    @Test
    void fingerprintLengthWithinLimit() {
        String body = words(80) + ". " + words(80) + ". " + words(80) + ".";
        CheckInput input = input(List.of(new TextBlock("b", "paragraph", body)), Set.of(), emptyRules());
        String fingerprint = BLOCK.run(input, testContext()).findings().getFirst().fingerprint();
        assertThat(fingerprint.length()).isLessThanOrEqualTo(255);
        assertThat(fingerprint).startsWith("style.long-sentences|run.long|");
    }

    @Test
    void blockResultPassesValidator() {
        CheckInput input = input(List.of(new TextBlock("b", "paragraph", threeLongInOneBlock())), Set.of(), emptyRules());
        BlockResult raw = BLOCK.run(input, testContext());
        var validated = new BlockResultValidator().validate(raw, input);
        assertThat(validated.findings()).hasSize(1);
    }

    @Test
    void cancellationReturnsBeforeScanCompletes() {
        AtomicBoolean cancelled = new AtomicBoolean(true);
        CheckInput input = input(threeLongBlocks(), Set.of(), emptyRules());
        assertThat(BLOCK.run(input, cancelledContext(cancelled)).findings()).isEmpty();
    }

    private static List<TextBlock> threeLongBlocks() {
        return List.of(
                new TextBlock("ba", "paragraph", longSentence()),
                new TextBlock("bb", "paragraph", longSentence()),
                new TextBlock("bc", "paragraph", longSentence()));
    }

    private static String threeLongInOneBlock() {
        return longSentence() + " " + longSentence() + " " + longSentence();
    }

    private static String longSentence() {
        return words(25) + ".";
    }

    private static String words(int count) {
        return String.join(" ", Collections.nCopies(count, "слово"));
    }

    private static OfficeRules emptyRules() {
        return new OfficeRules(null, List.of(), Set.of());
    }

    private static CheckInput input(List<TextBlock> blocks, Set<String> changed, OfficeRules rules) {
        String plain =
                String.join("\n", blocks.stream().map(TextBlock::text).toList());
        return new CheckInput(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                blocks,
                changed,
                plain,
                null,
                rules,
                null,
                List.of(),
                null,
                null);
    }

    private static BlockContext testContext() {
        return context(new AtomicBoolean(false));
    }

    private static BlockContext cancelledContext(AtomicBoolean cancelled) {
        return context(cancelled);
    }

    private static BlockContext context(AtomicBoolean cancelled) {
        return new BlockContext() {
            @Override
            public com.digitilius.editoriallab.llm.LlmGateway llm() {
                return null;
            }

            @Override
            public Clock clock() {
                return Clock.systemUTC();
            }

            @Override
            public boolean cancelled() {
                return cancelled.get();
            }

            @Override
            public org.slf4j.Logger log() {
                return NOPLogger.NOP_LOGGER;
            }

            @Override
            public com.digitilius.editoriallab.llm.CallContext callContext() {
                return new com.digitilius.editoriallab.llm.CallContext(
                        null,
                        null,
                        null,
                        null,
                        null,
                        com.digitilius.editoriallab.entity.Purpose.CHECK,
                        "test");
            }
        };
    }
}