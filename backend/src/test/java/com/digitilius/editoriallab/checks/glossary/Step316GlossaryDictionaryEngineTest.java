// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.glossary;

import com.digitilius.editoriallab.checks.glossary.GlossaryDictionaryEngine.GlossaryIndex;
import com.digitilius.editoriallab.checks.model.DictionaryEntrySnapshot;
import com.digitilius.editoriallab.checks.model.DictionarySnapshot;
import com.digitilius.editoriallab.entity.DictionaryKind;
import com.digitilius.editoriallab.entity.FindingSeverity;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class Step316GlossaryDictionaryEngineTest {

    private static final UUID DICT_ID = UUID.fromString("00000000-0000-4000-8000-000000000001");

    @Test
    void kafkaToApacheKafkaReplacement() {
        GlossaryIndex index = compile(glossaryEntry("Kafka", null, "Apache Kafka", null, null, null));
        List<GlossaryHit> hits = GlossaryDictionaryEngine.scan("Почему Kafka не очередь", index);
        assertThat(hits).hasSize(1);
        assertThat(hits.getFirst().replacement()).isEqualTo("Apache Kafka");
        assertThat(hits.getFirst().title()).isEqualTo("Глоссарий");
        assertThat(hits.getFirst().spanConflict()).isFalse();
    }

    @Test
    void canonicalTermWithVariantTriggersWrongForm() {
        GlossaryIndex index = compile(glossaryEntry("Apache Kafka", "Kafka", null, null, null, null));
        assertThat(GlossaryDictionaryEngine.scan("Почему Kafka не очередь", index)).hasSize(1);
        assertThat(GlossaryDictionaryEngine.scan("Почему Apache Kafka не очередь", index)).isEmpty();
    }

    @Test
    void variantLineTriggersReplacement() {
        GlossaryIndex index = compile(glossaryEntry("Apache Kafka", "Kafka\nKafku", "Apache Kafka", null, null, null));
        assertThat(GlossaryDictionaryEngine.scan("Текст Kafku здесь", index)).hasSize(1);
    }

    @Test
    void preferredBlankNoVariantsProducesNoTriggers() {
        GlossaryIndex index = compile(glossaryEntry("Только термин", null, null, null, null, null));
        assertThat(GlossaryDictionaryEngine.scan("Только термин в тексте", index)).isEmpty();
    }

    @Test
    void stopwordWithoutSuggestion() {
        GlossaryIndex index = compile(stopwordEntry("spam", null, null, null, null, null));
        List<GlossaryHit> hits = GlossaryDictionaryEngine.scan("Это spam сообщение", index);
        assertThat(hits).hasSize(1);
        assertThat(hits.getFirst().replacement()).isNull();
        assertThat(hits.getFirst().title()).isEqualTo("Запретная лексика");
    }

    @Test
    void styleguideTitle() {
        GlossaryIndex index = compile(styleguideEntry("email", null, "e-mail", null, null, null));
        GlossaryHit hit = GlossaryDictionaryEngine.scan("Пишите на email", index).getFirst();
        assertThat(hit.title()).isEqualTo("Стайлгайд");
    }

    @Test
    void caseSensitiveNoMatch() {
        GlossaryIndex index = compile(glossaryEntry("Kafka", null, "Apache Kafka", null, null, null));
        assertThat(GlossaryDictionaryEngine.scan("Почему kafka не очередь", index)).isEmpty();
    }

    @Test
    void wordBoundaryPrefixSuffix() {
        GlossaryIndex index = compile(glossaryEntry("Kafka", null, "Apache Kafka", null, null, null));
        assertThat(GlossaryDictionaryEngine.scan("Kafkaesque style", index)).isEmpty();
    }

    @Test
    void hyphenIsWordBoundary() {
        GlossaryIndex index = compile(glossaryEntry("ИТ", null, "IT", null, null, null));
        assertThat(GlossaryDictionaryEngine.scan("ИТ-компания растёт", index)).hasSize(1);
    }

    @Test
    void digitIsWordCharacter() {
        GlossaryIndex index = compile(glossaryEntry("ИТ", null, "IT", null, null, null));
        assertThat(GlossaryDictionaryEngine.scan("ИТ2 сектор", index)).isEmpty();
    }

    @Test
    void multiWordTriggerExactWhitespace() {
        GlossaryIndex index = compile(glossaryEntry("не то слово", null, "правильное слово", null, null, null));
        assertThat(GlossaryDictionaryEngine.scan("Про не то слово", index)).hasSize(1);
        assertThat(GlossaryDictionaryEngine.scan("Про не  то слово", index)).isEmpty();
    }

    @Test
    void longestMatchWinsOnOverlap() {
        DictionarySnapshot dict = new DictionarySnapshot(
                DictionaryKind.GLOSSARY,
                DICT_ID,
                "g",
                List.of(
                        new DictionaryEntrySnapshot("foo", null, "FOO", null, null, null),
                        new DictionaryEntrySnapshot("foo bar", null, "FOOBAR", null, null, null)));
        GlossaryIndex index = GlossaryDictionaryEngine.compile(List.of(dict));
        List<GlossaryHit> hits = GlossaryDictionaryEngine.scan("text foo bar end", index);
        assertThat(hits).hasSize(1);
        assertThat(hits.getFirst().matchedSpan()).isEqualTo("foo bar");
    }

    @Test
    void conflictingReplacementsMarkConflict() {
        DictionarySnapshot first = new DictionarySnapshot(
                DictionaryKind.GLOSSARY,
                DICT_ID,
                "g1",
                List.of(new DictionaryEntrySnapshot("dup", null, "A", null, null, null)));
        DictionarySnapshot second = new DictionarySnapshot(
                DictionaryKind.GLOSSARY,
                UUID.fromString("00000000-0000-4000-8000-000000000002"),
                "g2",
                List.of(new DictionaryEntrySnapshot("dup", null, "B", null, null, null)));
        GlossaryIndex index = GlossaryDictionaryEngine.compile(List.of(first, second));
        GlossaryHit hit = GlossaryDictionaryEngine.scan("dup word", index).getFirst();
        assertThat(hit.spanConflict()).isTrue();
        assertThat(hit.replacement()).isEqualTo("A");
    }

    @Test
    void entrySeverityUsed() {
        GlossaryIndex index = compile(glossaryEntry("Kafka", null, "Apache Kafka", null, null, FindingSeverity.ADVISORY));
        assertThat(GlossaryDictionaryEngine.scan("Kafka", index).getFirst().severity()).isEqualTo(FindingSeverity.ADVISORY);
    }

    @Test
    void nullSeverityDefaultsMandatory() {
        GlossaryIndex index = compile(glossaryEntry("Kafka", null, "Apache Kafka", null, null, null));
        assertThat(GlossaryDictionaryEngine.scan("Kafka", index).getFirst().severity()).isEqualTo(FindingSeverity.MANDATORY);
    }

    @Test
    void backtickSpanSkipped() {
        GlossaryIndex index = compile(glossaryEntry("Kafka", null, "Apache Kafka", null, null, null));
        assertThat(GlossaryDictionaryEngine.scan("Код `Kafka` в строке", index)).isEmpty();
    }

    @Test
    void blankTermSkipped() {
        GlossaryIndex index = compile(glossaryEntry("   ", null, "X", null, null, null));
        assertThat(index.rules()).isEmpty();
    }

    @Test
    void variantsOnlyWithoutPreferred() {
        GlossaryIndex index = compile(glossaryEntry("Правильно", "Неправильно", null, null, null, null));
        GlossaryHit hit = GlossaryDictionaryEngine.scan("Слово Неправильно тут", index).getFirst();
        assertThat(hit.replacement()).isNull();
        assertThat(GlossaryDictionaryEngine.scan("Слово Правильно тут", index)).isEmpty();
    }

    private static GlossaryIndex compile(DictionarySnapshot snapshot) {
        return GlossaryDictionaryEngine.compile(List.of(snapshot));
    }

    private static DictionarySnapshot glossaryEntry(
            String term,
            String variants,
            String preferred,
            String rule,
            String comment,
            FindingSeverity severity) {
        return new DictionarySnapshot(
                DictionaryKind.GLOSSARY,
                DICT_ID,
                "Office glossary",
                List.of(new DictionaryEntrySnapshot(term, variants, preferred, rule, comment, severity)));
    }

    private static DictionarySnapshot styleguideEntry(
            String term,
            String variants,
            String preferred,
            String rule,
            String comment,
            FindingSeverity severity) {
        return new DictionarySnapshot(
                DictionaryKind.STYLEGUIDE,
                DICT_ID,
                "Office styleguide",
                List.of(new DictionaryEntrySnapshot(term, variants, preferred, rule, comment, severity)));
    }

    private static DictionarySnapshot stopwordEntry(
            String term,
            String variants,
            String preferred,
            String rule,
            String comment,
            FindingSeverity severity) {
        return new DictionarySnapshot(
                DictionaryKind.STOPWORDS,
                DICT_ID,
                "Banned",
                List.of(new DictionaryEntrySnapshot(term, variants, preferred, rule, comment, severity)));
    }
}