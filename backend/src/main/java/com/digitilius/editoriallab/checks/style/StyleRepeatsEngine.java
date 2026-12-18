// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.style;

import com.digitilius.editoriallab.checks.model.TextBlock;
import com.digitilius.editoriallab.checks.style.ConcessivePhrases.Match;
import com.digitilius.editoriallab.checks.style.GlossaryRepeatExclusions.Index;
import com.digitilius.editoriallab.checks.style.StyleRepeatsHit.AnchorSpan;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Deterministic repeat signals on flat block text (UTF-16 offsets). */
public final class StyleRepeatsEngine {

    static final String RULE_NEARBY = "word.nearby";
    static final String RULE_FREQUENT = "word.frequent";
    static final String RULE_CONCESSIVE = "phrase.concessive";
    static final String RULE_OPENING_SENTENCE = "opening.sentence";
    static final String RULE_OPENING_PARAGRAPH = "opening.paragraph";

    private static final String TITLE_NEARBY = "Повтор слова рядом";
    private static final String TITLE_FREQUENT = "Слово повторяется слишком часто";
    private static final String TITLE_CONCESSIVE = "Много уступительных оборотов";
    private static final String TITLE_OPENING_SENTENCE = "Повторяется начало предложений";
    private static final String TITLE_OPENING_PARAGRAPH = "Повторяется начало абзацев";

    private StyleRepeatsEngine() {}

    public static List<RepeatTokenizer.WordSpan> wordsInBlocks(List<TextBlock> blocks) {
        List<RepeatTokenizer.WordSpan> all = new ArrayList<>();
        for (TextBlock block : blocks) {
            boolean[] mask = RepeatTokenizer.backtickMask(block.text());
            all.addAll(RepeatTokenizer.tokenizeBlock(block.blockId(), block.text(), mask));
        }
        return all;
    }

    public static List<StyleRepeatsHit> scanNearby(
            List<TextBlock> context, Index glossary, StyleRepeatsConfig config) {
        List<RepeatTokenizer.WordSpan> words = wordsInBlocks(context);
        List<StyleRepeatsHit> hits = new ArrayList<>();
        Map<String, Integer> lastIndex = new HashMap<>();
        int window = config.nearbyWordWindow();

        for (int idx = 0; idx < words.size(); idx++) {
            RepeatTokenizer.WordSpan span = words.get(idx);
            if (!GlossaryRepeatExclusions.countsForRepeat(glossary, span, words, idx)) {
                continue;
            }
            String key = span.normalized();
            Integer prev = lastIndex.get(key);
            if (prev != null && idx - prev < window) {
                hits.add(new StyleRepeatsHit(
                        RULE_NEARBY,
                        TITLE_NEARBY,
                        "Одно и то же слово дважды в коротком отрезке утомляет читателя.",
                        key,
                        List.of(new AnchorSpan(span.blockId(), span.start(), span.end()))));
            }
            lastIndex.put(key, idx);
        }
        return hits;
    }

    public static List<StyleRepeatsHit> scanFrequent(TextBlock block, Index glossary, StyleRepeatsConfig config) {
        if (block == null || block.text() == null || block.text().isEmpty()) {
            return List.of();
        }
        boolean[] mask = RepeatTokenizer.backtickMask(block.text());
        List<RepeatTokenizer.WordSpan> words =
                RepeatTokenizer.tokenizeBlock(block.blockId(), block.text(), mask);
        Map<String, Integer> counts = new LinkedHashMap<>();
        Map<String, RepeatTokenizer.WordSpan> first = new LinkedHashMap<>();

        for (int idx = 0; idx < words.size(); idx++) {
            RepeatTokenizer.WordSpan span = words.get(idx);
            if (!GlossaryRepeatExclusions.countsForRepeat(glossary, span, words, idx)) {
                continue;
            }
            String key = span.normalized();
            counts.merge(key, 1, Integer::sum);
            first.putIfAbsent(key, span);
        }

        List<StyleRepeatsHit> hits = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            if (entry.getValue() < config.frequentMinCount()) {
                continue;
            }
            RepeatTokenizer.WordSpan span = first.get(entry.getKey());
            hits.add(new StyleRepeatsHit(
                    RULE_FREQUENT,
                    TITLE_FREQUENT,
                    "Слово «" + span.surface() + "» встречается в абзаце " + entry.getValue() + " раз.",
                    entry.getKey(),
                    List.of(new AnchorSpan(span.blockId(), span.start(), span.end()))));
        }
        return hits;
    }

    public static StyleRepeatsHit scanConcessiveDocument(
            List<TextBlock> documentBlocks, StyleRepeatsConfig config) {
        List<Match> matches = new ArrayList<>();
        for (TextBlock block : documentBlocks) {
            boolean[] mask = RepeatTokenizer.backtickMask(block.text());
            matches.addAll(ConcessivePhrases.findAll(block.blockId(), block.text(), mask));
        }
        if (matches.size() <= config.concessiveMaxOccurrences()) {
            return null;
        }
        List<AnchorSpan> anchors = new ArrayList<>();
        for (Match match : matches) {
            anchors.add(new AnchorSpan(match.blockId(), match.start(), match.end()));
        }
        return new StyleRepeatsHit(
                RULE_CONCESSIVE,
                TITLE_CONCESSIVE,
                "Частые уступительные обороты («да, но», «конечно, однако» и подобные) делают текст механическим.",
                "concessive",
                anchors);
    }

    public static List<StyleRepeatsHit> scanOpeningSentences(
            List<TextBlock> context, Index glossary, StyleRepeatsConfig config) {
        List<StyleRepeatsHit> hits = new ArrayList<>();
        Map<String, List<PrefixOccurrence>> byPrefix = new LinkedHashMap<>();
        int prefixWords = config.openingPrefixWords();

        for (TextBlock block : context) {
            boolean[] mask = RepeatTokenizer.backtickMask(block.text());
            for (SentenceBoundaries.Span sentence : SentenceBoundaries.sentences(block.text(), mask)) {
                String sentenceText = block.text().substring(sentence.start(), sentence.end());
                boolean[] sentenceMask = sliceMask(mask, sentence.start(), sentence.end());
                List<RepeatTokenizer.WordSpan> words =
                        RepeatTokenizer.tokenizeBlock(block.blockId(), sentenceText, sentenceMask);
                if (words.isEmpty()) {
                    continue;
                }
                PrefixOccurrence occ = prefixOccurrence(block, sentence, words, prefixWords, glossary);
                if (occ == null) {
                    continue;
                }
                byPrefix.computeIfAbsent(occ.normalizedPrefix(), k -> new ArrayList<>()).add(occ);
            }
        }

        for (Map.Entry<String, List<PrefixOccurrence>> entry : byPrefix.entrySet()) {
            List<PrefixOccurrence> occs = entry.getValue();
            if (occs.size() < config.openingMinOccurrences()) {
                continue;
            }
            for (int i = 1; i < occs.size(); i++) {
                PrefixOccurrence occ = occs.get(i);
                hits.add(new StyleRepeatsHit(
                        RULE_OPENING_SENTENCE,
                        TITLE_OPENING_SENTENCE,
                        "Повторяющееся начало предложений звучит как шаблон.",
                        entry.getKey(),
                        List.of(new AnchorSpan(occ.blockId(), occ.start(), occ.end()))));
            }
        }
        return hits;
    }

    public static List<StyleRepeatsHit> scanOpeningParagraphs(
            List<TextBlock> context, Index glossary, StyleRepeatsConfig config) {
        List<StyleRepeatsHit> hits = new ArrayList<>();
        Map<String, List<PrefixOccurrence>> byPrefix = new LinkedHashMap<>();
        int prefixWords = config.openingPrefixWords();

        for (TextBlock block : context) {
            boolean[] mask = RepeatTokenizer.backtickMask(block.text());
            List<RepeatTokenizer.WordSpan> words =
                    RepeatTokenizer.tokenizeBlock(block.blockId(), block.text(), mask);
            if (words.isEmpty()) {
                continue;
            }
            PrefixOccurrence occ = prefixOccurrence(block, new SentenceBoundaries.Span(0, block.text().length()), words,
                    prefixWords, glossary);
            if (occ == null) {
                continue;
            }
            byPrefix.computeIfAbsent(occ.normalizedPrefix(), k -> new ArrayList<>()).add(occ);
        }

        for (Map.Entry<String, List<PrefixOccurrence>> entry : byPrefix.entrySet()) {
            List<PrefixOccurrence> occs = entry.getValue();
            if (occs.size() < config.openingMinOccurrences()) {
                continue;
            }
            for (int i = 1; i < occs.size(); i++) {
                PrefixOccurrence occ = occs.get(i);
                hits.add(new StyleRepeatsHit(
                        RULE_OPENING_PARAGRAPH,
                        TITLE_OPENING_PARAGRAPH,
                        "Повторяющееся начало абзацев звучит как шаблон.",
                        entry.getKey(),
                        List.of(new AnchorSpan(occ.blockId(), occ.start(), occ.end()))));
            }
        }
        return hits;
    }

    private static boolean[] sliceMask(boolean[] mask, int from, int to) {
        if (mask == null || mask.length == 0) {
            return new boolean[Math.max(0, to - from)];
        }
        int len = to - from;
        boolean[] slice = new boolean[len];
        for (int i = 0; i < len; i++) {
            int src = from + i;
            if (src < mask.length) {
                slice[i] = mask[src];
            }
        }
        return slice;
    }

    private record PrefixOccurrence(String blockId, int start, int end, String normalizedPrefix) {}

    private static PrefixOccurrence prefixOccurrence(
            TextBlock block,
            SentenceBoundaries.Span sentence,
            List<RepeatTokenizer.WordSpan> wordsInSentence,
            int prefixWords,
            Index glossary) {
        int taken = 0;
        int prefixStart = -1;
        int prefixEnd = -1;
        StringBuilder prefixKey = new StringBuilder();
        boolean hasSignificant = false;
        int minLen = 4;

        for (int idx = 0; idx < wordsInSentence.size() && taken < prefixWords; idx++) {
            RepeatTokenizer.WordSpan span = wordsInSentence.get(idx);
            if (prefixStart < 0) {
                prefixStart = sentence.start() + span.start();
            }
            prefixEnd = sentence.start() + span.end();
            if (prefixKey.length() > 0) {
                prefixKey.append(' ');
            }
            prefixKey.append(span.normalized());
            if (RepeatTokenizer.isSignificant(span.normalized(), minLen)
                    && !GlossaryRepeatExclusions.isExcluded(glossary, wordsInSentence, idx)) {
                hasSignificant = true;
            }
            taken++;
        }
        if (taken < prefixWords || !hasSignificant) {
            return null;
        }
        return new PrefixOccurrence(
                block.blockId(), prefixStart, prefixEnd, StyleRepeatsFingerprint.normalizeKey(prefixKey.toString()));
    }
}