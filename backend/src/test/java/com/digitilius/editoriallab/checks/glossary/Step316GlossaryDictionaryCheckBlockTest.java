// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.glossary;

import com.digitilius.editoriallab.checks.anchor.AnchorResolver;
import com.digitilius.editoriallab.checks.engine.BlockResultValidator;
import com.digitilius.editoriallab.checks.model.AnchorDraft;
import com.digitilius.editoriallab.checks.model.BlockResult;
import com.digitilius.editoriallab.checks.model.CheckInput;
import com.digitilius.editoriallab.checks.model.DictionaryEntrySnapshot;
import com.digitilius.editoriallab.checks.model.DictionarySnapshot;
import com.digitilius.editoriallab.checks.model.FindingDraft;
import com.digitilius.editoriallab.checks.model.OfficeRules;
import com.digitilius.editoriallab.checks.model.PendingGlossaryEntrySnapshot;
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

class Step316GlossaryDictionaryCheckBlockTest {

    private static final String BLOCK_ID = "b_p1a0000002";
    private static final UUID GLOSSARY_DICT_ID = UUID.fromString("00000000-0000-4000-8000-000000000010");
    private static final GlossaryDictionaryCheckBlock BLOCK = new GlossaryDictionaryCheckBlock();

    @Test
    void pendingReviewTermEmitsAdvisoryFindingWithEntryId() {
        UUID entryId = UUID.fromString("00000000-0000-4000-8000-000000000099");
        PendingGlossaryEntrySnapshot pending =
                new PendingGlossaryEntrySnapshot(entryId, "PendingTerm", null, "Утверждённый термин", null);
        OfficeRules rules = new OfficeRules(null, List.of(), Set.of(), List.of(pending));
        FindingDraft finding = singleFinding("В тексте PendingTerm встречается", rules);
        assertThat(finding.severity()).isEqualTo(FindingSeverity.ADVISORY);
        assertThat(finding.glossaryEntryId()).isEqualTo(entryId);
        assertThat(finding.title()).isEqualTo("Спорный термин: PendingTerm");
        assertThat(finding.autoFix()).isFalse();
    }

    @Test
    void kafkaReplacementAutoFix() {
        String text = "Почему Kafka не очередь";
        FindingDraft finding = singleFinding(text, kafkaGlossaryRules());
        assertThat(finding.type()).isEqualTo(FindingType.GLOSSARY);
        assertThat(finding.title()).isEqualTo("Глоссарий");
        assertThat(finding.suggestion().replace()).isEqualTo("Apache Kafka");
        assertThat(finding.autoFix()).isTrue();
        assertThat(finding.severity()).isEqualTo(FindingSeverity.MANDATORY);
        resolveAnchor(text, finding);
    }

    @Test
    void stopwordNoAutoFix() {
        String text = "Это spam здесь";
        FindingDraft finding = singleFinding(text, stopwordRules());
        assertThat(finding.suggestion()).isNull();
        assertThat(finding.autoFix()).isFalse();
        assertThat(finding.title()).isEqualTo("Запретная лексика");
    }

    @Test
    void conflictingReplacementsDisableAutoFix() {
        DictionarySnapshot a = new DictionarySnapshot(
                DictionaryKind.GLOSSARY,
                GLOSSARY_DICT_ID,
                "g1",
                List.of(new DictionaryEntrySnapshot("dup", null, "A", null, null, null)));
        DictionarySnapshot b = new DictionarySnapshot(
                DictionaryKind.GLOSSARY,
                UUID.fromString("00000000-0000-4000-8000-000000000011"),
                "g2",
                List.of(new DictionaryEntrySnapshot("dup", null, "B", null, null, null)));
        FindingDraft finding = singleFinding("dup", new OfficeRules(null, List.of(a, b), Set.of()));
        assertThat(finding.autoFix()).isFalse();
        assertThat(finding.suggestion().replace()).isEqualTo("A");
    }

    @Test
    void advisoryStillAllowsAutoFixWhenUnambiguous() {
        DictionarySnapshot glossary = new DictionarySnapshot(
                DictionaryKind.GLOSSARY,
                GLOSSARY_DICT_ID,
                "g",
                List.of(new DictionaryEntrySnapshot(
                        "Kafka", null, "Apache Kafka", null, null, FindingSeverity.ADVISORY)));
        FindingDraft finding = singleFinding("Kafka", new OfficeRules(null, List.of(glossary), Set.of()));
        assertThat(finding.severity()).isEqualTo(FindingSeverity.ADVISORY);
        assertThat(finding.autoFix()).isTrue();
    }

    @Test
    void codeBlockSkipped() {
        CheckInput input = input(
                List.of(new TextBlock(BLOCK_ID, "codeBlock", "Kafka")),
                Set.of(),
                kafkaGlossaryRules());
        assertThat(BLOCK.run(input, testContext()).findings()).isEmpty();
    }

    @Test
    void blockquoteParagraphScanned() {
        CheckInput input = input(
                List.of(new TextBlock(BLOCK_ID, "blockquote", "Про Kafka")),
                Set.of(),
                kafkaGlossaryRules());
        assertThat(BLOCK.run(input, testContext()).findings()).hasSize(1);
    }

    @Test
    void changedBlocksFilter() {
        String blockA = "b_a";
        String blockB = "b_b";
        CheckInput input = input(
                List.of(
                        new TextBlock(blockA, "paragraph", "Kafka"),
                        new TextBlock(blockB, "paragraph", "Kafka")),
                Set.of(blockA),
                kafkaGlossaryRules());
        BlockResult result = BLOCK.run(input, testContext());
        assertThat(result.findings()).hasSize(1);
        AnchorDraft.ByOffsets anchor =
                (AnchorDraft.ByOffsets) result.findings().getFirst().anchors().getFirst();
        assertThat(anchor.blockId()).isEqualTo(blockA);
    }

    @Test
    void fingerprintStableAndWithinLimit() {
        String span = "Kafka";
        String fp1 = GlossaryFingerprint.build(DictionaryKind.GLOSSARY, "Kafka", span);
        String fp2 = GlossaryFingerprint.build(DictionaryKind.GLOSSARY, "Kafka", span);
        assertThat(fp1).isEqualTo(fp2);
        assertThat(fp1).startsWith("glossary.dictionary|glossary|Kafka|");
        assertThat(fp1.length()).isLessThanOrEqualTo(255);
    }

    @Test
    void fingerprintUsesSha256WhenTooLong() {
        String span = "x".repeat(300);
        String fp = GlossaryFingerprint.build(DictionaryKind.GLOSSARY, "term", span);
        assertThat(fp.length()).isLessThanOrEqualTo(255);
        assertThat(fp).contains("|sha256:");
    }

    @Test
    void suppressedFingerprintDroppedByValidator() {
        String text = "Kafka";
        BlockResult raw = run(text, kafkaGlossaryRules());
        String fingerprint = raw.findings().getFirst().fingerprint();
        OfficeRules rules = new OfficeRules(null, kafkaGlossaryRules().dictionaries(), Set.of(fingerprint));
        CheckInput input = input(List.of(new TextBlock(BLOCK_ID, "paragraph", text)), Set.of(), rules);
        BlockResultValidator.ValidatedBlockOutput validated =
                new BlockResultValidator().validate(raw, input);
        assertThat(validated.findings()).isEmpty();
        assertThat(validated.metrics().get("suppressedFindings")).isEqualTo(1);
    }

    @Test
    void cancellationReturnsPartialResult() {
        AtomicBoolean cancelled = new AtomicBoolean(false);
        BlockContext ctx = new BlockContext() {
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
        CheckInput input = input(
                List.of(
                        new TextBlock("b1", "paragraph", "Kafka"),
                        new TextBlock("b2", "paragraph", "Kafka")),
                Set.of(),
                kafkaGlossaryRules());
        cancelled.set(true);
        assertThat(BLOCK.run(input, ctx).findings()).isEmpty();
    }

    @Test
    void emptyDictionariesReportZeroEntries() {
        BlockResult result = run("Kafka", new OfficeRules(null, List.of(), Set.of()));
        assertThat(result.report().get("entriesLoaded")).isEqualTo(0);
        assertThat(result.findings()).isEmpty();
    }

    @Test
    void reportCountsFindingsByKind() {
        DictionarySnapshot glossary = new DictionarySnapshot(
                DictionaryKind.GLOSSARY,
                GLOSSARY_DICT_ID,
                "g",
                List.of(new DictionaryEntrySnapshot("Kafka", null, "Apache Kafka", null, null, null)));
        DictionarySnapshot stop = new DictionarySnapshot(
                DictionaryKind.STOPWORDS,
                UUID.fromString("00000000-0000-4000-8000-000000000012"),
                "s",
                List.of(new DictionaryEntrySnapshot("spam", null, null, null, null, null)));
        String text = "Kafka and spam";
        BlockResult result = run(text, new OfficeRules(null, List.of(glossary, stop), Set.of()));
        @SuppressWarnings("unchecked")
        Map<String, Number> byKind = (Map<String, Number>) result.report().get("findingsByKind");
        assertThat(byKind.get("glossary").intValue()).isEqualTo(1);
        assertThat(byKind.get("stopwords").intValue()).isEqualTo(1);
    }

    private static OfficeRules kafkaGlossaryRules() {
        DictionarySnapshot glossary = new DictionarySnapshot(
                DictionaryKind.GLOSSARY,
                GLOSSARY_DICT_ID,
                "Office glossary",
                List.of(new DictionaryEntrySnapshot("Kafka", null, "Apache Kafka", null, null, null)));
        return new OfficeRules(null, List.of(glossary), Set.of());
    }

    private static OfficeRules stopwordRules() {
        DictionarySnapshot stop = new DictionarySnapshot(
                DictionaryKind.STOPWORDS,
                UUID.fromString("00000000-0000-4000-8000-000000000013"),
                "Banned",
                List.of(new DictionaryEntrySnapshot("spam", null, null, null, null, null)));
        return new OfficeRules(null, List.of(stop), Set.of());
    }

    private static FindingDraft singleFinding(String text, OfficeRules rules) {
        List<FindingDraft> findings = run(text, rules).findings();
        assertThat(findings).hasSize(1);
        return findings.getFirst();
    }

    private static BlockResult run(String text, OfficeRules rules) {
        CheckInput input = input(List.of(new TextBlock(BLOCK_ID, "paragraph", text)), Set.of(), rules);
        return BLOCK.run(input, testContext());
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
                return false;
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

    private static void resolveAnchor(String text, FindingDraft finding) {
        Map<String, TextBlock> blocks = new HashMap<>();
        blocks.put(BLOCK_ID, new TextBlock(BLOCK_ID, "paragraph", text));
        AnchorDraft.ByOffsets draft = (AnchorDraft.ByOffsets) finding.anchors().getFirst();
        var resolved = AnchorResolver.resolveByOffsets(draft, blocks);
        assertThat(resolved.quote()).isEqualTo(text.substring(draft.start(), draft.end()));
    }
}