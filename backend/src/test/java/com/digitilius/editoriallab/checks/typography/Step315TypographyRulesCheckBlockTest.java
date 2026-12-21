// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.typography;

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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.slf4j.helpers.NOPLogger;

import static org.assertj.core.api.Assertions.assertThat;

class Step315TypographyRulesCheckBlockTest {

    private static final String BLOCK_ID = "b_p1a0000002";
    private static final TypographyRulesCheckBlock BLOCK = new TypographyRulesCheckBlock();
    private static final TypographyRulesConfig ALL_ON = new TypographyRulesConfig(true, true, true);

    @Test
    void quotesStraightReplacesAsciiPairWithCyrillic() {
        String text = "Он сказал \"привет\" всем.";
        FindingDraft finding = singleFinding(text, ALL_ON, "quotes.straight");
        assertThat(text.substring(10, 18)).isEqualTo("\"привет\"");
        assertThat(finding.suggestion().replace()).isEqualTo("\u00ABпривет\u00BB");
        assertThat(finding.title()).isEqualTo("Кавычки");
        assertThat(finding.severity()).isEqualTo(FindingSeverity.MANDATORY);
        assertThat(finding.autoFix()).isTrue();
        assertThat(finding.claimStatus()).isNull();
        resolveAnchor(text, finding);
    }

    @Test
    void quotesSkipsLatinOnlyInner() {
        String text = "See \"foo\" here.";
        assertThat(run(text, ALL_ON).findings()).isEmpty();
    }

    @Test
    void quotesSkipsInsideBackticks() {
        String text = "Код `" + "\"текст\"" + "` в строке.";
        OfficeRules quotesOnly = new OfficeRules("{\"dash\":false,\"nbsp\":false}", List.of(), Set.of());
        assertThat(run(text, quotesOnly).findings()).isEmpty();
    }

    @Test
    void quotesDisabledByEnConfig() {
        String text = "Он сказал \"привет\".";
        BlockResult result = run(text, new OfficeRules("{\"quotes\":\"en\"}", List.of(), Set.of()));
        assertThat(result.findings()).isEmpty();
    }

    @Test
    void dashHyphenSpaced() {
        String text = "Одно - другое";
        FindingDraft finding = singleFinding(text, ALL_ON, "dash.hyphen");
        AnchorDraft.ByOffsets anchor = (AnchorDraft.ByOffsets) finding.anchors().getFirst();
        assertThat(text.substring(anchor.start(), anchor.end())).isEqualTo(" - ");
        assertThat(finding.suggestion().replace()).isEqualTo(" \u2014 ");
        assertThat(finding.title()).isEqualTo("Тире");
        resolveAnchor(text, finding);
    }

    @Test
    void dashSkipsListMarker() {
        String text = "- элемент списка";
        assertThat(run(text, ALL_ON).findings()).isEmpty();
    }

    @Test
    void dashSkipsHyphenInWord() {
        assertThat(run("кто-то", ALL_ON).findings()).isEmpty();
    }

    @Test
    void dashSkipsNumericRange() {
        assertThat(run("2020 - 2021 годы", ALL_ON).findings())
                .noneMatch(f -> "Тире".equals(f.title()));
    }

    @Test
    void dashDoubleHyphenSpaced() {
        String text = "Одно -- другое";
        FindingDraft finding = singleFinding(text, ALL_ON, "dash.double-hyphen");
        assertThat(finding.suggestion().replace()).isEqualTo(" \u2014 ");
        resolveAnchor(text, finding);
    }

    @Test
    void dashSkipsTightDoubleHyphen() {
        assertThat(run("flag --value", ALL_ON).findings()).isEmpty();
    }

    @Test
    void nbspShortWord() {
        String text = "Пришёл в дом";
        FindingDraft finding = singleFinding(text, ALL_ON, "nbsp.short-word");
        int start = ((AnchorDraft.ByOffsets) finding.anchors().getFirst()).start();
        int end = ((AnchorDraft.ByOffsets) finding.anchors().getFirst()).end();
        assertThat(text.substring(start, end)).isEqualTo("в ");
        assertThat(finding.suggestion().replace()).isEqualTo("в\u00A0");
        assertThat(finding.title()).isEqualTo("Неразрывный пробел");
        resolveAnchor(text, finding);
    }

    @Test
    void nbspConsecutiveShortWords() {
        String text = "а не в том";
        List<FindingDraft> findings = run(text, ALL_ON).findings();
        assertThat(findings).hasSize(3);
        assertThat(findings.stream()
                        .map(f -> (AnchorDraft.ByOffsets) f.anchors().getFirst())
                        .map(a -> text.substring(a.start(), a.end()))
                        .toList())
                .containsExactly("а ", "не ", "в ");
    }

    @Test
    void nbspBeforeEmDash() {
        String text = "Слово — продолжение";
        FindingDraft finding = singleFinding(text, ALL_ON, "nbsp.before-dash");
        assertThat(finding.suggestion().replace()).isEqualTo("\u00A0");
        resolveAnchor(text, finding);
    }

    @Test
    void nbspPercent() {
        String text = "Рост 50 % за год";
        FindingDraft finding = singleFinding(text, ALL_ON, "nbsp.number-unit");
        resolveAnchor(text, finding);
    }

    @Test
    void nbspPercentAtEndOfBlock() {
        String text = "Рост 50 %";
        FindingDraft finding = singleFinding(text, ALL_ON, "nbsp.number-unit");
        AnchorDraft.ByOffsets a = (AnchorDraft.ByOffsets) finding.anchors().getFirst();
        assertThat(a.start()).isEqualTo(text.length() - 2);
        resolveAnchor(text, finding);
    }

    @Test
    void nbspNumberSignAtStartOfBlock() {
        String text = "\u2116 5 в списке";
        FindingDraft finding = singleFinding(text, ALL_ON, "nbsp.number-unit");
        AnchorDraft.ByOffsets a = (AnchorDraft.ByOffsets) finding.anchors().getFirst();
        assertThat(a.start()).isEqualTo(1);
    }

    @Test
    void nbspNumberSign() {
        String text = "Пункт \u2116 5 важен";
        FindingDraft finding = singleFinding(text, ALL_ON, "nbsp.number-unit");
        resolveAnchor(text, finding);
    }

    @Test
    void nbspCityAbbreviation() {
        String text = "Живёт в Москве г.";
        FindingDraft finding = singleFinding(text, ALL_ON, "nbsp.number-unit");
        resolveAnchor(text, finding);
    }

    @Test
    void codeBlockSkipped() {
        String text = "\"код\" - тест";
        CheckInput input = input(
                List.of(new TextBlock(BLOCK_ID, "codeBlock", text)),
                Set.of(),
                new OfficeRules(null, List.of(), Set.of()));
        assertThat(BLOCK.run(input, testContext()).findings()).isEmpty();
    }

    @Test
    void changedBlocksFilter() {
        String blockA = "b_a";
        String blockB = "b_b";
        String textA = "Он \"текст\".";
        String textB = "Одно - другое";
        CheckInput input = input(
                List.of(new TextBlock(blockA, "paragraph", textA), new TextBlock(blockB, "paragraph", textB)),
                Set.of(blockA),
                new OfficeRules(null, List.of(), Set.of()));
        BlockResult result = BLOCK.run(input, testContext());
        assertThat(result.findings()).hasSize(1);
        AnchorDraft.ByOffsets anchor =
                (AnchorDraft.ByOffsets) result.findings().getFirst().anchors().getFirst();
        assertThat(anchor.blockId()).isEqualTo(blockA);
    }

    @Test
    void overlapKeepsEarlierLongerSpan() {
        String text = "и - и";
        List<TypographyHit> hits = TypographyRulesEngine.scan(text, ALL_ON);
        assertThat(hits).hasSize(1);
        assertThat(hits.getFirst().ruleId()).isEqualTo("dash.hyphen");
    }

    @Test
    void emojiSurrogatePairPreservesOffsets() {
        String emoji = "\uD83D\uDE00";
        String text = emoji + " в дом";
        FindingDraft finding = singleFinding(text, ALL_ON, "nbsp.short-word");
        int start = ((AnchorDraft.ByOffsets) finding.anchors().getFirst()).start();
        assertThat(start).isGreaterThan(1);
        assertThat(text.substring(start, start + 2)).isEqualTo("в ");
        resolveAnchor(text, finding);
    }

    @Test
    void fingerprintStableAndWithinLimit() {
        String span = "\"тест\"";
        String fp1 = TypographyFingerprint.build("quotes.straight", span);
        String fp2 = TypographyFingerprint.build("quotes.straight", span);
        assertThat(fp1).isEqualTo(fp2);
        assertThat(fp1).startsWith("typography.rules|quotes.straight|");
        assertThat(fp1.length()).isLessThanOrEqualTo(255);
    }

    @Test
    void fingerprintUsesSha256WhenTooLong() {
        String span = "x".repeat(300);
        String fp = TypographyFingerprint.build("nbsp.short-word", span);
        assertThat(fp.length()).isLessThanOrEqualTo(255);
        assertThat(fp).contains("|sha256:");
    }

    @Test
    void suppressedFingerprintDroppedByValidator() {
        String text = "Он \"тест\".";
        BlockResult raw = run(text, ALL_ON);
        String fingerprint = raw.findings().getFirst().fingerprint();
        OfficeRules rules = new OfficeRules(null, List.of(), Set.of(fingerprint));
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
                        new TextBlock("b1", "paragraph", "Он \"а\"."),
                        new TextBlock("b2", "paragraph", "Он \"б\".")),
                Set.of(),
                new OfficeRules(null, List.of(), Set.of()));
        cancelled.set(true);
        BlockResult result = BLOCK.run(input, ctx);
        assertThat(result.findings()).isEmpty();
    }

    @Test
    void disableAllRulesYieldsNoFindings() {
        String text = "Он \"тест\" - слово -- ещё в дом 50 %";
        OfficeRules rules = new OfficeRules("{\"quotes\":false,\"dash\":false,\"nbsp\":false}", List.of(), Set.of());
        assertThat(run(text, rules).findings()).isEmpty();
    }

    private static FindingDraft singleFinding(String text, TypographyRulesConfig config, String ruleId) {
        List<FindingDraft> findings = engineFindings(text, config);
        assertThat(findings).isNotEmpty();
        FindingDraft match =
                findings.stream().filter(f -> f.fingerprint().contains("|" + ruleId + "|")).findFirst().orElseThrow();
        return match;
    }

    private static List<FindingDraft> engineFindings(String text, TypographyRulesConfig config) {
        List<TypographyHit> hits = TypographyRulesEngine.scan(text, config);
        return hits.stream()
                .map(hit -> new FindingDraft(
                        FindingType.TYPOGRAPHY,
                        FindingSeverity.MANDATORY,
                        hit.title(),
                        hit.explanation(),
                        List.of(new AnchorDraft.ByOffsets(BLOCK_ID, hit.start(), hit.end())),
                        new com.digitilius.editoriallab.checks.model.Suggestion(hit.replacement()),
                        true,
                        TypographyFingerprint.build(hit.ruleId(), text.substring(hit.start(), hit.end())),
                        null,
                        null,
                        List.of()))
                .toList();
    }

    private static BlockResult run(String text, TypographyRulesConfig config) {
        return run(text, new OfficeRules(null, List.of(), Set.of()), config);
    }

    private static BlockResult run(String text, OfficeRules rules) {
        return run(text, rules, ALL_ON);
    }

    private static BlockResult run(String text, OfficeRules rules, TypographyRulesConfig ignored) {
        CheckInput input =
                input(List.of(new TextBlock(BLOCK_ID, "paragraph", text)), Set.of(), rules);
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