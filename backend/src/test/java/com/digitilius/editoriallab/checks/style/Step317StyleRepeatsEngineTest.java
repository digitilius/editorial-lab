// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.style;

import com.digitilius.editoriallab.checks.model.TextBlock;
import com.digitilius.editoriallab.checks.style.GlossaryRepeatExclusions.Index;
import com.digitilius.editoriallab.checks.style.StyleRepeatsHit.AnchorSpan;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class Step317StyleRepeatsEngineTest {

    private static final StyleRepeatsConfig CONFIG = StyleRepeatsConfig.defaults();
    private static final Index EMPTY_GLOSSARY = GlossaryRepeatExclusions.compile(List.of());

    @Test
    void nearbyWithinWindow() {
        String text = "Мы строили дом. Потом снова строили забор.";
        List<TextBlock> ctx = List.of(new TextBlock("b1", "paragraph", text));
        var hits = StyleRepeatsEngine.scanNearby(ctx, EMPTY_GLOSSARY, CONFIG);
        assertThat(hits).hasSize(1);
        assertThat(hits.getFirst().ruleId()).isEqualTo("word.nearby");
        AnchorSpan a = hits.getFirst().anchors().getFirst();
        assertThat(text.substring(a.start(), a.end())).isEqualTo("строили");
    }

    @Test
    void nearbyCaseInsensitiveAndYo() {
        String text = "Ёжик ёжик рядом тут стоит";
        List<TextBlock> ctx = List.of(new TextBlock("b1", "paragraph", text));
        assertThat(StyleRepeatsEngine.scanNearby(ctx, EMPTY_GLOSSARY, CONFIG)).isNotEmpty();
    }

    @Test
    void nearbyIgnoresShortAndFunctionWords() {
        String text = "Мы и мы и мы и мы и мы и";
        assertThat(StyleRepeatsEngine.scanNearby(
                        List.of(new TextBlock("b", "paragraph", text)), EMPTY_GLOSSARY, CONFIG))
                .isEmpty();
    }

    @Test
    void nearbySkipsBackticks() {
        String text = "Только `строили` и `строили` в коде";
        assertThat(StyleRepeatsEngine.scanNearby(
                        List.of(new TextBlock("b", "paragraph", text)), EMPTY_GLOSSARY, CONFIG))
                .isEmpty();
    }

    @Test
    void frequentAtThreshold() {
        String word = "Kafka";
        String text = String.join(" ", List.of(word, word, word, word, word));
        var hits = StyleRepeatsEngine.scanFrequent(new TextBlock("b", "paragraph", text), EMPTY_GLOSSARY, CONFIG);
        assertThat(hits).hasSize(1);
        assertThat(hits.getFirst().ruleId()).isEqualTo("word.frequent");
        assertThat(hits.getFirst().explanation()).contains("5");
    }

    @Test
    void glossarySingleWordExclusion() {
        var index = glossaryIndex("kafka");
        String text = "kafka kafka kafka kafka kafka kafka kafka";
        assertThat(StyleRepeatsEngine.scanFrequent(new TextBlock("b", "paragraph", text), index, CONFIG))
                .isEmpty();
    }

    @Test
    void glossaryMultiWordPhraseExclusionOnlyInPhrase() {
        var index = glossaryPhraseIndex("Apache Kafka", "Apache Kafka");
        String inPhrase = "Apache Kafka Apache Kafka Apache Kafka Apache Kafka Apache Kafka";
        assertThat(StyleRepeatsEngine.scanFrequent(new TextBlock("b", "paragraph", inPhrase), index, CONFIG))
                .isEmpty();
        String standalone = "Kafka Kafka Kafka Kafka Kafka";
        assertThat(StyleRepeatsEngine.scanFrequent(new TextBlock("b", "paragraph", standalone), index, CONFIG))
                .hasSize(1);
    }

    @Test
    void concessiveDocumentThreshold() {
        List<TextBlock> doc = List.of(
                new TextBlock("b1", "paragraph", "Да, но один."),
                new TextBlock("b2", "paragraph", "Да но два."),
                new TextBlock("b3", "paragraph", "да, но три."));
        StyleRepeatsHit hit = StyleRepeatsEngine.scanConcessiveDocument(doc, CONFIG);
        assertThat(hit).isNotNull();
        assertThat(hit.anchors()).hasSize(3);
    }

    @Test
    void concessiveBelowThreshold() {
        List<TextBlock> doc = List.of(
                new TextBlock("b1", "paragraph", "Да, но один."), new TextBlock("b2", "paragraph", "Да но два."));
        assertThat(StyleRepeatsEngine.scanConcessiveDocument(doc, CONFIG)).isNull();
    }

    @Test
    void openingSentenceRepeatedPrefix() {
        String text = "По опыту участников секции началось. По опыту участников секции продолжилось.";
        var hits = StyleRepeatsEngine.scanOpeningSentences(
                List.of(new TextBlock("b", "paragraph", text)), EMPTY_GLOSSARY, CONFIG);
        assertThat(hits).hasSize(1);
        assertThat(hits.getFirst().ruleId()).isEqualTo("opening.sentence");
    }

    @Test
    void openingParagraphRepeatedPrefix() {
        List<TextBlock> blocks = List.of(
                new TextBlock("b1", "paragraph", "По опыту участников дальше текст."),
                new TextBlock("b2", "paragraph", "По опыту участников другой абзац."));
        var hits = StyleRepeatsEngine.scanOpeningParagraphs(blocks, EMPTY_GLOSSARY, CONFIG);
        assertThat(hits).hasSize(1);
        assertThat(hits.getFirst().ruleId()).isEqualTo("opening.paragraph");
    }

    @Test
    void hyphenatedToken() {
        List<RepeatTokenizer.WordSpan> spans = RepeatTokenizer.tokenizeBlock(
                "b", "кто-то кто-то", RepeatTokenizer.backtickMask("кто-то кто-то"));
        assertThat(spans).hasSize(2);
        assertThat(spans.getFirst().normalized()).isEqualTo("кто-то");
    }

    @Test
    void fingerprintLength() {
        String fp = StyleRepeatsFingerprint.build("word.nearby", "x".repeat(400));
        assertThat(fp.length()).isLessThanOrEqualTo(255);
        assertThat(fp).contains("sha256:");
    }

    private static Index glossaryIndex(String term) {
        return GlossaryRepeatExclusions.compile(List.of(new com.digitilius.editoriallab.checks.model.DictionarySnapshot(
                com.digitilius.editoriallab.entity.DictionaryKind.GLOSSARY,
                java.util.UUID.randomUUID(),
                "g",
                List.of(new com.digitilius.editoriallab.checks.model.DictionaryEntrySnapshot(
                        term, null, null, null, null, null)))));
    }

    private static Index glossaryPhraseIndex(String term, String preferred) {
        return GlossaryRepeatExclusions.compile(List.of(new com.digitilius.editoriallab.checks.model.DictionarySnapshot(
                com.digitilius.editoriallab.entity.DictionaryKind.GLOSSARY,
                java.util.UUID.randomUUID(),
                "g",
                List.of(new com.digitilius.editoriallab.checks.model.DictionaryEntrySnapshot(
                        term, null, preferred, null, null, null)))));
    }
}