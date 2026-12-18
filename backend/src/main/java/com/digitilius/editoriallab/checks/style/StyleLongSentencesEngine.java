// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.style;

import com.digitilius.editoriallab.checks.model.TextBlock;
import com.digitilius.editoriallab.checks.style.StyleLongSentencesHit.AnchorSpan;
import java.util.ArrayList;
import java.util.List;

/** Document-order long-sentence runs (word-count only, no syntax). */
public final class StyleLongSentencesEngine {

    static final String RULE_RUN_LONG = "run.long";
    static final String TITLE_RUN_LONG = "Длинные предложения подряд";

    private StyleLongSentencesEngine() {}

    public record ScanResult(List<StyleLongSentencesHit> hits, int sentences, int longSentences) {}

    public static ScanResult scanDocument(List<TextBlock> blocks, StyleLongSentencesConfig config) {
        List<ClassifiedSentence> stream = new ArrayList<>();
        for (TextBlock block : blocks) {
            if (block == null || "codeBlock".equals(block.type())) {
                continue;
            }
            String text = block.text();
            if (text == null || text.isEmpty()) {
                continue;
            }
            boolean[] mask = RepeatTokenizer.backtickMask(text);
            for (SentenceBoundaries.Span sentence : SentenceBoundaries.sentences(text, mask)) {
                String sentenceText = text.substring(sentence.start(), sentence.end());
                boolean[] sentenceMask = sliceMask(mask, sentence.start(), sentence.end());
                int wordCount = RepeatTokenizer.tokenizeBlock(
                                block.blockId(), sentenceText, sentenceMask)
                        .size();
                boolean longSentence = wordCount >= config.longMinWords();
                stream.add(new ClassifiedSentence(
                        block.blockId(), sentence.start(), sentence.end(), sentenceText, longSentence));
            }
        }

        int longCount = 0;
        for (ClassifiedSentence s : stream) {
            if (s.longSentence()) {
                longCount++;
            }
        }

        List<StyleLongSentencesHit> hits = new ArrayList<>();
        int i = 0;
        while (i < stream.size()) {
            if (!stream.get(i).longSentence()) {
                i++;
                continue;
            }
            int runStart = i;
            while (i < stream.size() && stream.get(i).longSentence()) {
                i++;
            }
            int runLen = i - runStart;
            if (runLen < config.minRunLength()) {
                continue;
            }
            List<AnchorSpan> anchors = new ArrayList<>(runLen);
            StringBuilder fingerprintText = new StringBuilder();
            for (int j = runStart; j < i; j++) {
                ClassifiedSentence s = stream.get(j);
                anchors.add(new AnchorSpan(s.blockId(), s.start(), s.end()));
                if (fingerprintText.length() > 0) {
                    fingerprintText.append(' ');
                }
                fingerprintText.append(s.text());
            }
            hits.add(new StyleLongSentencesHit(
                    RULE_RUN_LONG,
                    TITLE_RUN_LONG,
                    explanation(runLen),
                    fingerprintText.toString(),
                    anchors));
        }

        return new ScanResult(hits, stream.size(), longCount);
    }

    static String explanation(int count) {
        String noun = pluralPredlozhenie(count);
        String adj = (count % 10 == 1 && count % 100 != 11) ? "длинное" : "длинных";
        return "Подряд идут "
                + count
                + " "
                + adj
                + " "
                + noun
                + " без коротких — читателю труднее удерживать нить.";
    }

    private static String pluralPredlozhenie(int n) {
        int mod10 = n % 10;
        int mod100 = n % 100;
        if (mod10 == 1 && mod100 != 11) {
            return "предложение";
        }
        if (mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14)) {
            return "предложения";
        }
        return "предложений";
    }

    private static boolean[] sliceMask(boolean[] mask, int from, int to) {
        if (mask == null || mask.length == 0) {
            return new boolean[Math.max(0, to - from)];
        }
        int len = to - from;
        boolean[] slice = new boolean[len];
        for (int idx = 0; idx < len; idx++) {
            int src = from + idx;
            if (src < mask.length) {
                slice[idx] = mask[src];
            }
        }
        return slice;
    }

    private record ClassifiedSentence(
            String blockId, int start, int end, String text, boolean longSentence) {}
}