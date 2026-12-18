// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.style;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Word spans with UTF-16 offsets; skips backtick-masked regions. */
public final class RepeatTokenizer {

    private RepeatTokenizer() {}

    public record WordSpan(String blockId, int start, int end, String surface, String normalized) {}

    public static List<WordSpan> tokenizeBlock(String blockId, String text, boolean[] inBacktick) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        List<WordSpan> spans = new ArrayList<>();
        int len = text.length();
        int i = 0;
        while (i < len) {
            if (masked(inBacktick, i) || !isTokenStart(text, i)) {
                i++;
                continue;
            }
            int start = i;
            i++;
            while (i < len) {
                char ch = text.charAt(i);
                if (masked(inBacktick, i)) {
                    break;
                }
                if (Character.isLetterOrDigit(ch)) {
                    i++;
                } else if (ch == '-' && canHyphenExtend(text, start, i)) {
                    i++;
                } else {
                    break;
                }
            }
            String surface = text.substring(start, i);
            spans.add(new WordSpan(blockId, start, i, surface, normalizeToken(surface)));
        }
        return spans;
    }

    public static boolean[] backtickMask(String text) {
        if (text == null || text.isEmpty()) {
            return new boolean[0];
        }
        boolean[] inside = new boolean[text.length()];
        boolean in = false;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '`') {
                in = !in;
            } else if (in) {
                inside[i] = true;
            }
        }
        return inside;
    }

    static String normalizeToken(String surface) {
        return surface.toLowerCase(Locale.ROOT).replace('ё', 'е');
    }

    static boolean isSignificant(String normalized, int minLength) {
        if (normalized.length() < minLength) {
            return false;
        }
        if (isPurelyNumeric(normalized)) {
            return false;
        }
        return !RussianFunctionWords.WORDS.contains(normalized);
    }

    private static boolean isPurelyNumeric(String token) {
        for (int i = 0; i < token.length(); i++) {
            if (!Character.isDigit(token.charAt(i))) {
                return false;
            }
        }
        return !token.isEmpty();
    }

    private static boolean isTokenStart(String text, int i) {
        return Character.isLetterOrDigit(text.charAt(i));
    }

    private static boolean canHyphenExtend(String text, int tokenStart, int hyphenPos) {
        if (hyphenPos <= tokenStart) {
            return false;
        }
        char before = text.charAt(hyphenPos - 1);
        if (hyphenPos + 1 >= text.length()) {
            return false;
        }
        char after = text.charAt(hyphenPos + 1);
        return Character.isLetter(before) && Character.isLetter(after);
    }

    private static boolean masked(boolean[] mask, int i) {
        return mask != null && i < mask.length && mask[i];
    }
}