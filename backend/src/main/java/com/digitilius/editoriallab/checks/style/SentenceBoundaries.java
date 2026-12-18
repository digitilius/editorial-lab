// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.style;

import java.util.ArrayList;
import java.util.List;

/** Simple sentence span detection (regex MVP). */
final class SentenceBoundaries {

    private SentenceBoundaries() {}

    record Span(int start, int end) {}

    static List<Span> sentences(String text, boolean[] inBacktick) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        List<Span> spans = new ArrayList<>();
        int len = text.length();
        int sentenceStart = 0;
        int i = 0;
        while (i < len) {
            char ch = text.charAt(i);
            if (ch == '\n' || ch == '\r') {
                addSentence(spans, text, inBacktick, sentenceStart, i);
                while (i < len && (text.charAt(i) == '\n' || text.charAt(i) == '\r')) {
                    i++;
                }
                sentenceStart = i;
                continue;
            }
            if (ch == '.' || ch == '!' || ch == '?') {
                int punctEnd = i + 1;
                while (punctEnd < len && isPunctuation(text.charAt(punctEnd))) {
                    punctEnd++;
                }
                int after = punctEnd;
                while (after < len && Character.isWhitespace(text.charAt(after))) {
                    after++;
                }
                addSentence(spans, text, inBacktick, sentenceStart, punctEnd);
                sentenceStart = after;
                i = after;
                continue;
            }
            i++;
        }
        addSentence(spans, text, inBacktick, sentenceStart, len);
        return spans;
    }

    private static boolean isPunctuation(char ch) {
        return ch == '.' || ch == '!' || ch == '?';
    }

    private static void addSentence(
            List<Span> spans, String text, boolean[] inBacktick, int start, int end) {
        int trimStart = start;
        while (trimStart < end && Character.isWhitespace(text.charAt(trimStart))) {
            trimStart++;
        }
        int trimEnd = end;
        while (trimEnd > trimStart && Character.isWhitespace(text.charAt(trimEnd - 1))) {
            trimEnd--;
        }
        if (trimStart >= trimEnd) {
            return;
        }
        if (masked(inBacktick, trimStart, trimEnd)) {
            return;
        }
        spans.add(new Span(trimStart, trimEnd));
    }

    private static boolean masked(boolean[] mask, int start, int end) {
        if (mask == null) {
            return false;
        }
        for (int i = start; i < end; i++) {
            if (i < mask.length && mask[i]) {
                return true;
            }
        }
        return false;
    }
}