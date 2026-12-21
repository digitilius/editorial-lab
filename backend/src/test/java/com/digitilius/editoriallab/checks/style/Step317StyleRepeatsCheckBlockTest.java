// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.style;

import com.digitilius.editoriallab.checks.anchor.AnchorResolver;
import com.digitilius.editoriallab.checks.engine.BlockResultValidator;
import com.digitilius.editoriallab.checks.model.AnchorDraft;
import com.digitilius.editoriallab.checks.model.BlockResult;
import com.digitilius.editoriallab.checks.model.CheckInput;
import com.digitilius.editoriallab.checks.model.DictionaryEntrySnapshot;
import com.digitilius.editoriallab.checks.model.DictionarySnapshot;
import com.digitilius.editoriallab.checks.model.FindingDraft;
import com.digitilius.editoriallab.checks.model.OfficeRules;
import com.digitilius.editoriallab.checks.model.TextBlock;
import com.digitilius.editoriallab.checks.spi.BlockContext;
import com.digitilius.editoriallab.entity.DictionaryKind;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingType;
import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.slf4j.helpers.NOPLogger;

import static org.assertj.core.api.Assertions.assertThat;

class Step317StyleRepeatsCheckBlockTest {

    private static final StyleRepeatsCheckBlock BLOCK = new StyleRepeatsCheckBlock();

    @Test
    void descriptorMatchesContract() {
        assertThat(BLOCK.descriptor().id()).isEqualTo("style.repeats");
        assertThat(BLOCK.descriptor().autoFixCapable()).isFalse();
        assertThat(BLOCK.descriptor().version()).isEqualTo(1);
    }

    @Test
    void codeBlockSkipped() {
        CheckInput input = input(
                List.of(new TextBlock("c", "codeBlock", "строили строили строили строили строили")),
                Set.of(),
                emptyRules());
        assertThat(BLOCK.run(input, testContext()).findings()).isEmpty();
    }

    @Test
    void neighborRepeatAcrossBlocksWhenMiddleChanged() {
        String a = "Мы строили дом.";
        String b = "Потом снова строили.";
        String c = "Далее идёт текст.";
        CheckInput input = input(
                List.of(
                        new TextBlock("ba", "paragraph", a),
                        new TextBlock("bb", "paragraph", b),
                        new TextBlock("bc", "paragraph", c)),
                Set.of("bb"),
                emptyRules());
        BlockResult result = BLOCK.run(input, testContext());
        assertThat(result.findings()).isNotEmpty();
        boolean nearbyOnChanged = result.findings().stream()
                .filter(f -> "Повтор слова рядом".equals(f.title()))
                .flatMap(f -> f.anchors().stream())
                .anyMatch(a0 -> a0 instanceof AnchorDraft.ByOffsets bo && "bb".equals(bo.blockId()));
        assertThat(nearbyOnChanged).isTrue();
    }

    @Test
    void changedBlockRunDoesNotEmitBeyondNeighbors() {
        String far = "строили строили строили строили строили";
        CheckInput input = input(
                List.of(
                        new TextBlock("near", "paragraph", "текст"),
                        new TextBlock("changed", "paragraph", "Мы строили. Снова строили."),
                        new TextBlock("next", "paragraph", "промежуточный"),
                        new TextBlock("far", "paragraph", far)),
                Set.of("changed"),
                emptyRules());
        BlockResult result = BLOCK.run(input, testContext());
        assertThat(result.findings().stream().noneMatch(f -> f.anchors().stream()
                        .anyMatch(a -> a instanceof AnchorDraft.ByOffsets bo && "far".equals(bo.blockId()))))
                .isTrue();
    }

    @Test
    void frequentSuppressesNearbyInSameBlock() {
        String word = "строили";
        String text = String.join(" ", java.util.Collections.nCopies(5, word));
        BlockResult result = runSingleBlock(text);
        long nearby = result.findings().stream()
                .filter(f -> f.title().equals("Повтор слова рядом"))
                .count();
        long frequent = result.findings().stream()
                .filter(f -> f.title().equals("Слово повторяется слишком часто"))
                .count();
        assertThat(frequent).isEqualTo(1);
        assertThat(nearby).isZero();
    }

    @Test
    void advisoryStyleFindingFields() {
        FindingDraft f = runSingleBlock("Мы строили. Снова строили.").findings().getFirst();
        assertThat(f.type()).isEqualTo(FindingType.STYLE);
        assertThat(f.severity()).isEqualTo(FindingSeverity.ADVISORY);
        assertThat(f.suggestion()).isNull();
        assertThat(f.autoFix()).isFalse();
        assertThat(f.claimStatus()).isNull();
    }

    @Test
    void glossaryKafkaNotFlaggedAsRepeat() {
        DictionarySnapshot glossary = new DictionarySnapshot(
                DictionaryKind.GLOSSARY,
                UUID.randomUUID(),
                "g",
                List.of(new DictionaryEntrySnapshot("Kafka", null, "Apache Kafka", null, null, null)));
        OfficeRules rules = new OfficeRules(null, List.of(glossary), Set.of());
        String text = "Kafka Kafka Kafka Kafka Kafka";
        CheckInput input = input(List.of(new TextBlock("b", "paragraph", text)), Set.of(), rules);
        assertThat(BLOCK.run(input, testContext()).findings()).isEmpty();
    }

    @Test
    void suppressedFingerprintDroppedByValidator() {
        BlockResult raw = runSingleBlock("Мы строили. Снова строили.");
        assertThat(raw.findings()).isNotEmpty();
        String fingerprint = raw.findings().getFirst().fingerprint();
        OfficeRules rules = new OfficeRules(null, List.of(), Set.of(fingerprint));
        CheckInput input = input(
                List.of(new TextBlock("b", "paragraph", "Мы строили. Снова строили.")), Set.of(), rules);
        var validated = new BlockResultValidator().validate(raw, input);
        assertThat(validated.findings()).isEmpty();
    }

    @Test
    void anchorsResolveByOffsets() {
        String text = "Мы строили. Снова строили.";
        FindingDraft finding = runSingleBlock(text).findings().getFirst();
        Map<String, TextBlock> blocks = new HashMap<>();
        blocks.put("b", new TextBlock("b", "paragraph", text));
        AnchorDraft.ByOffsets draft = (AnchorDraft.ByOffsets) finding.anchors().getFirst();
        var resolved = AnchorResolver.resolveByOffsets(draft, blocks);
        assertThat(resolved.quote()).isEqualTo(text.substring(draft.start(), draft.end()));
    }

    @Test
    void cancellationReturnsPartialResult() {
        AtomicBoolean cancelled = new AtomicBoolean(true);
        CheckInput input = input(
                List.of(
                        new TextBlock("b1", "paragraph", "Мы строили. Снова строили."),
                        new TextBlock("b2", "paragraph", "Мы строили. Снова строили.")),
                Set.of(),
                emptyRules());
        assertThat(BLOCK.run(input, cancelledContext(cancelled)).findings()).isEmpty();
    }

    private static BlockContext cancelledContext(AtomicBoolean flag) {
        return context(flag);
    }

    private static BlockResult runSingleBlock(String text) {
        CheckInput input = input(List.of(new TextBlock("b", "paragraph", text)), Set.of(), emptyRules());
        return BLOCK.run(input, testContext());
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