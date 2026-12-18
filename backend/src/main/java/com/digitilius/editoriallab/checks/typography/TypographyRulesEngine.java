// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.typography;

import com.digitilius.editoriallab.entity.FindingType;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** Deterministic Russian typography rules on flat block text (UTF-16 offsets). */
public final class TypographyRulesEngine {

    private static final String TITLE_QUOTES = "Кавычки";
    private static final String EXPL_QUOTES =
            "В русском тексте используются кавычки-«ёлочки», а не прямые кавычки.";
    private static final String TITLE_DASH = "Тире";
    private static final String EXPL_DASH = "Между частями предложения ставится длинное тире (—), а не дефис.";
    private static final String TITLE_NBSP = "Неразрывный пробел";
    private static final String EXPL_NBSP =
            "Здесь нужен неразрывный пробел, чтобы слова не разрывались при переносе строки.";

    private static final Set<String> SHORT_WORDS = Set.of(
            "а", "в", "и", "к", "о", "с", "у", "я", "бы", "во", "да", "до", "же", "за", "из", "ко", "ли", "на", "не",
            "ни", "но", "об", "от", "по", "со", "то", "А", "В", "И", "К", "О", "С", "У", "Я", "Бы", "Во", "Да", "До",
            "Же", "За", "Из", "Ко", "Ли", "На", "Не", "Ни", "Но", "Об", "От", "По", "Со", "То");

    private TypographyRulesEngine() {}

    public static List<TypographyHit> scan(String text, TypographyRulesConfig config) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        List<TypographyHit> hits = new ArrayList<>();
        if (config.quotesRu()) {
            scanStraightQuotes(text, hits);
        }
        if (config.dash()) {
            scanSpaceHyphen(text, hits);
            scanDoubleHyphen(text, hits);
        }
        if (config.nbsp()) {
            scanNbspShortWord(text, hits);
            scanNbspBeforeDash(text, hits);
            scanNbspNumberUnit(text, hits);
        }
        return resolveOverlaps(hits, text);
    }

    private static void scanStraightQuotes(String text, List<TypographyHit> hits) {
        boolean[] inBacktick = backtickMask(text);
        int len = text.length();
        for (int i = 0; i < len; i++) {
            if (text.charAt(i) != '"' || inBacktick[i]) {
                continue;
            }
            if (!isQuoteOpenContext(text, i)) {
                continue;
            }
            int close = findClosingQuote(text, i + 1);
            if (close < 0) {
                continue;
            }
            String inner = text.substring(i + 1, close);
            if (inner.isEmpty() || inner.indexOf('\n') >= 0 || inner.indexOf('"') >= 0) {
                continue;
            }
            if (!containsCyrillic(inner)) {
                continue;
            }
            String replacement = "\u00AB" + inner + "\u00BB";
            hits.add(new TypographyHit(
                    "quotes.straight",
                    i,
                    close + 1,
                    replacement,
                    FindingType.TYPOGRAPHY,
                    TITLE_QUOTES,
                    EXPL_QUOTES));
            i = close;
        }
    }

    private static boolean[] backtickMask(String text) {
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

    private static boolean isQuoteOpenContext(String text, int quoteIndex) {
        if (quoteIndex == 0) {
            return true;
        }
        char before = text.charAt(quoteIndex - 1);
        return Character.isWhitespace(before)
                || before == '('
                || before == '['
                || before == '{'
                || before == '\u2014'
                || before == '\u2013';
    }

    private static int findClosingQuote(String text, int from) {
        int len = text.length();
        for (int i = from; i < len; i++) {
            if (text.charAt(i) != '"') {
                continue;
            }
            if (i + 1 >= len || isClosingQuoteAllowedAfter(text.charAt(i + 1))) {
                return i;
            }
        }
        return -1;
    }

    private static boolean isClosingQuoteAllowedAfter(char ch) {
        return Character.isWhitespace(ch) || isClosingPunctuation(ch);
    }

    private static boolean isClosingPunctuation(char ch) {
        return switch (ch) {
            case '.', ',', ';', ':', '!', '?', ')', ']', '}', '\u2026' -> true;
            default -> false;
        };
    }

    private static boolean containsCyrillic(String s) {
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            if (Character.UnicodeScript.of(cp) == Character.UnicodeScript.CYRILLIC) {
                return true;
            }
            i += Character.charCount(cp);
        }
        return false;
    }

    private static void scanSpaceHyphen(String text, List<TypographyHit> hits) {
        int len = text.length();
        for (int i = 1; i < len - 1; i++) {
            if (text.charAt(i) != '-') {
                continue;
            }
            if (text.charAt(i - 1) != ' ' || text.charAt(i + 1) != ' ') {
                continue;
            }
            if (isListMarkerHyphen(text, i) || isNumericRangeHyphen(text, i)) {
                continue;
            }
            String span = text.substring(i - 1, i + 2);
            String replacement = " \u2014 ";
            hits.add(new TypographyHit(
                    "dash.hyphen",
                    i - 1,
                    i + 2,
                    replacement,
                    FindingType.TYPOGRAPHY,
                    TITLE_DASH,
                    EXPL_DASH));
            i += 1;
        }
    }

    private static boolean isListMarkerHyphen(String text, int hyphenIndex) {
        int lineStart = hyphenIndex;
        while (lineStart > 0 && text.charAt(lineStart - 1) != '\n') {
            lineStart--;
        }
        for (int j = lineStart; j < hyphenIndex; j++) {
            char ch = text.charAt(j);
            if (ch != ' ' && ch != '\t') {
                return false;
            }
        }
        return true;
    }

    /** Spaced hyphen between numbers ("2020 - 2021") is a range, not a dash between clauses. */
    private static boolean isNumericRangeHyphen(String text, int hyphenIndex) {
        return hyphenIndex >= 2
                && hyphenIndex + 2 < text.length()
                && Character.isDigit(text.charAt(hyphenIndex - 2))
                && Character.isDigit(text.charAt(hyphenIndex + 2));
    }

    private static void scanDoubleHyphen(String text, List<TypographyHit> hits) {
        int len = text.length();
        for (int i = 1; i < len - 2; i++) {
            if (text.charAt(i) != '-' || text.charAt(i + 1) != '-') {
                continue;
            }
            if (text.charAt(i - 1) != ' ' || text.charAt(i + 2) != ' ') {
                continue;
            }
            hits.add(new TypographyHit(
                    "dash.double-hyphen",
                    i - 1,
                    i + 3,
                    " \u2014 ",
                    FindingType.TYPOGRAPHY,
                    TITLE_DASH,
                    EXPL_DASH));
            i += 2;
        }
    }

    private static void scanNbspShortWord(String text, List<TypographyHit> hits) {
        int len = text.length();
        for (int i = 0; i < len; i++) {
            int wordStart = i;
            int wordEnd = wordStart;
            while (wordEnd < len && isWordChar(text.charAt(wordEnd))) {
                wordEnd++;
            }
            String word = text.substring(wordStart, wordEnd);
            if (!SHORT_WORDS.contains(word)) {
                i = wordEnd;
                continue;
            }
            if (!isShortWordLeftBoundary(text, wordStart)) {
                i = wordEnd;
                continue;
            }
            if (wordEnd >= len || text.charAt(wordEnd) != ' ') {
                i = wordEnd;
                continue;
            }
            int afterSpace = wordEnd + 1;
            if (afterSpace >= len || !isShortWordFollower(text.charAt(afterSpace))) {
                i = wordEnd;
                continue;
            }
            String replacement = word + "\u00A0";
            hits.add(new TypographyHit(
                    "nbsp.short-word",
                    wordStart,
                    wordEnd + 1,
                    replacement,
                    FindingType.TYPOGRAPHY,
                    TITLE_NBSP,
                    EXPL_NBSP));
            // Continue at the space so the next word (possibly another short word) is examined.
            i = wordEnd;
        }
    }

    private static boolean isWordChar(char ch) {
        return Character.isLetter(ch) || ch == '\u0451' || ch == '\u0401';
    }

    private static boolean isShortWordLeftBoundary(String text, int wordStart) {
        if (wordStart == 0) {
            return true;
        }
        char before = text.charAt(wordStart - 1);
        return before == ' ' || before == '\t' || before == '\n' || before == '(' || before == '[' || before == '{';
    }

    private static boolean isShortWordFollower(char ch) {
        return Character.isLetterOrDigit(ch) || ch == '\u00AB' || ch == '"';
    }

    private static void scanNbspBeforeDash(String text, List<TypographyHit> hits) {
        int len = text.length();
        for (int i = 1; i < len; i++) {
            if (text.charAt(i - 1) != ' ') {
                continue;
            }
            char dash = text.charAt(i);
            if (dash != '\u2014' && dash != '\u2013') {
                continue;
            }
            if (i < 2 || Character.isWhitespace(text.charAt(i - 2))) {
                continue;
            }
            hits.add(new TypographyHit(
                    "nbsp.before-dash",
                    i - 1,
                    i,
                    "\u00A0",
                    FindingType.TYPOGRAPHY,
                    TITLE_NBSP,
                    EXPL_NBSP));
        }
    }

    private static void scanNbspNumberUnit(String text, List<TypographyHit> hits) {
        int len = text.length();
        for (int i = 0; i < len - 1; i++) {
            if (i > 0 && text.charAt(i) == ' ' && text.charAt(i + 1) == '%' && Character.isDigit(text.charAt(i - 1))) {
                addNbspSpaceHit(hits, i);
                continue;
            }
            if (text.charAt(i) == '\u2116' && i + 1 < len && text.charAt(i + 1) == ' ' && i + 2 < len
                    && Character.isDigit(text.charAt(i + 2))) {
                addNbspSpaceHit(hits, i + 1);
                continue;
            }
            if (i + 2 < len && text.charAt(i) == ' ' && text.charAt(i + 1) == '\u0433' && text.charAt(i + 2) == '.') {
                if (i > 0 && (Character.isDigit(text.charAt(i - 1)) || isCapitalizedWordBefore(text, i))) {
                    addNbspSpaceHit(hits, i);
                }
            }
        }
    }

    private static boolean isCapitalizedWordBefore(String text, int spaceIndex) {
        int end = spaceIndex;
        int start = end;
        while (start > 0 && isWordChar(text.charAt(start - 1))) {
            start--;
        }
        if (start >= end) {
            return false;
        }
        char first = text.charAt(start);
        return Character.isUpperCase(first);
    }

    private static void addNbspSpaceHit(List<TypographyHit> hits, int spaceIndex) {
        hits.add(new TypographyHit(
                "nbsp.number-unit",
                spaceIndex,
                spaceIndex + 1,
                "\u00A0",
                FindingType.TYPOGRAPHY,
                TITLE_NBSP,
                EXPL_NBSP));
    }

    static List<TypographyHit> resolveOverlaps(List<TypographyHit> hits, String text) {
        if (hits.isEmpty()) {
            return List.of();
        }
        List<TypographyHit> sorted = new ArrayList<>(hits);
        sorted.sort(Comparator.comparingInt(TypographyHit::start).thenComparingInt(h -> -(h.end() - h.start())));

        List<TypographyHit> accepted = new ArrayList<>();
        int lastEnd = 0;
        for (TypographyHit hit : sorted) {
            if (hit.start() < lastEnd) {
                continue;
            }
            String original = text.substring(hit.start(), hit.end());
            if (original.equals(hit.replacement())) {
                continue;
            }
            accepted.add(hit);
            lastEnd = hit.end();
        }
        accepted.sort(Comparator.comparingInt(TypographyHit::start));
        return accepted;
    }
}