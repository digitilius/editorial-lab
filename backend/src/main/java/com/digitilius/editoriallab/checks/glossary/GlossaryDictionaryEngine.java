// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.glossary;

import com.digitilius.editoriallab.checks.model.DictionaryEntrySnapshot;
import com.digitilius.editoriallab.checks.model.DictionarySnapshot;
import com.digitilius.editoriallab.entity.DictionaryKind;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;

/** Deterministic glossary / styleguide / stopwords scan on flat block text (UTF-16 offsets). */
public final class GlossaryDictionaryEngine {

    private static final String TITLE_GLOSSARY = "Глоссарий";
    private static final String TITLE_STYLEGUIDE = "Стайлгайд";
    private static final String TITLE_STOPWORDS = "Запретная лексика";

    private GlossaryDictionaryEngine() {}

    public record GlossaryIndex(List<CompiledGlossaryRule> rules, int entriesLoaded) {}

    public static GlossaryIndex compile(List<DictionarySnapshot> dictionaries) {
        if (dictionaries == null || dictionaries.isEmpty()) {
            return new GlossaryIndex(List.of(), 0);
        }
        List<CompiledGlossaryRule> rules = new ArrayList<>();
        int entriesLoaded = 0;
        for (int dictIdx = 0; dictIdx < dictionaries.size(); dictIdx++) {
            DictionarySnapshot snapshot = dictionaries.get(dictIdx);
            DictionaryKind kind = snapshot.kind();
            List<DictionaryEntrySnapshot> entries = snapshot.entries();
            entriesLoaded += entries.size();
            for (int entryIdx = 0; entryIdx < entries.size(); entryIdx++) {
                DictionaryEntrySnapshot entry = entries.get(entryIdx);
                String canonical = canonicalForEntry(kind, entry);
                List<String> triggers = triggersForEntry(kind, entry, canonical);
                String replacement = replacementForEntry(kind, entry);
                for (String trigger : triggers) {
                    rules.add(CompiledGlossaryRule.from(
                            trigger, kind, dictIdx, entryIdx, entry, replacement, canonical));
                }
            }
        }
        return new GlossaryIndex(List.copyOf(rules), entriesLoaded);
    }

    private static String canonicalForEntry(DictionaryKind kind, DictionaryEntrySnapshot entry) {
        String term = trimOrNull(entry.term());
        if (term == null) {
            return "";
        }
        if (kind == DictionaryKind.STOPWORDS) {
            return term;
        }
        String preferred = trimOrNull(entry.preferred());
        return preferred != null ? preferred : term;
    }

    private static List<String> triggersForEntry(
            DictionaryKind kind, DictionaryEntrySnapshot entry, String canonical) {
        String term = trimOrNull(entry.term());
        if (term == null) {
            return List.of();
        }
        String preferred = trimOrNull(entry.preferred());
        List<String> variants = GlossaryVariants.parseVariants(entry.variants());

        if (kind == DictionaryKind.STOPWORDS) {
            return dedupeTriggers(term, variants, null);
        }

        if (preferred == null && variants.isEmpty()) {
            return List.of();
        }

        return dedupeTriggers(term, variants, canonical);
    }

    private static String replacementForEntry(DictionaryKind kind, DictionaryEntrySnapshot entry) {
        if (kind == DictionaryKind.STOPWORDS) {
            return null;
        }
        String preferred = trimOrNull(entry.preferred());
        return preferred;
    }

    private static List<String> dedupeTriggers(String term, List<String> variants, String excludeCanonical) {
        LinkedHashSet<String> ordered = new LinkedHashSet<>();
        ordered.add(term);
        ordered.addAll(variants);
        List<String> result = new ArrayList<>();
        for (String trigger : ordered) {
            if (excludeCanonical != null && trigger.equals(excludeCanonical)) {
                continue;
            }
            result.add(trigger);
        }
        return result;
    }

    private static String trimOrNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public static List<GlossaryHit> scan(String text, GlossaryIndex index) {
        if (text == null || text.isEmpty() || index.rules().isEmpty()) {
            return List.of();
        }
        boolean[] inBacktick = backtickMask(text);
        List<RawHit> raw = new ArrayList<>();
        for (CompiledGlossaryRule rule : index.rules()) {
            collectMatches(text, rule, inBacktick, raw);
        }
        if (raw.isEmpty()) {
            return List.of();
        }
        return resolveAndEmit(text, raw);
    }

    private static void collectMatches(
            String text, CompiledGlossaryRule rule, boolean[] inBacktick, List<RawHit> raw) {
        String trigger = rule.trigger();
        if (trigger.isEmpty()) {
            return;
        }
        int len = text.length();
        int from = 0;
        while (from <= len - trigger.length()) {
            int at = text.indexOf(trigger, from);
            if (at < 0) {
                break;
            }
            int end = at + trigger.length();
            if (matchInsideBackticks(inBacktick, at, end)) {
                from = at + 1;
                continue;
            }
            if (hasWordBoundaries(text, at, end)
                    && !insideCanonicalOccurrence(text, at, end, rule.canonical(), trigger.length())) {
                raw.add(new RawHit(at, end, rule));
                from = end;
            } else {
                from = at + 1;
            }
        }
    }

    private static boolean matchInsideBackticks(boolean[] inBacktick, int start, int end) {
        for (int i = start; i < end; i++) {
            if (inBacktick[i]) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasWordBoundaries(String text, int start, int end) {
        if (start > 0 && isWordChar(text.charAt(start - 1))) {
            return false;
        }
        if (end < text.length() && isWordChar(text.charAt(end))) {
            return false;
        }
        return true;
    }

    static boolean isWordChar(char ch) {
        return Character.isLetterOrDigit(ch) || ch == '_';
    }

    private static boolean insideCanonicalOccurrence(
            String text, int start, int end, String canonical, int triggerLength) {
        if (canonical == null
                || canonical.isEmpty()
                || canonical.length() <= triggerLength
                || canonical.length() < end - start) {
            return false;
        }
        int searchFrom = 0;
        while (searchFrom < text.length()) {
            int at = text.indexOf(canonical, searchFrom);
            if (at < 0) {
                break;
            }
            int canEnd = at + canonical.length();
            if (start >= at && end <= canEnd) {
                return true;
            }
            searchFrom = at + 1;
        }
        return false;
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

    private record RawHit(int start, int end, CompiledGlossaryRule rule) {}

    private static List<GlossaryHit> resolveAndEmit(String text, List<RawHit> raw) {
        List<RawHit> sorted = new ArrayList<>(raw);
        sorted.sort(Comparator.comparingInt((RawHit h) -> -(h.end() - h.start()))
                .thenComparingInt(RawHit::start)
                .thenComparingInt(h -> h.rule().dictionaryOrder())
                .thenComparingInt(h -> h.rule().entryOrder())
                .thenComparing(h -> h.rule().trigger()));

        List<RawHit> kept = new ArrayList<>();
        boolean[] occupied = new boolean[text.length()];
        for (RawHit hit : sorted) {
            if (overlaps(occupied, hit.start(), hit.end())) {
                continue;
            }
            markOccupied(occupied, hit.start(), hit.end());
            kept.add(hit);
        }

        kept.sort(Comparator.comparingInt(RawHit::start));

        List<GlossaryHit> result = new ArrayList<>();
        for (RawHit hit : kept) {
            String span = text.substring(hit.start(), hit.end());
            CompiledGlossaryRule rule = hit.rule();
            boolean conflict = hasSpanConflict(raw, hit.start(), hit.end(), rule.replacement());
            result.add(new GlossaryHit(
                    hit.start(),
                    hit.end(),
                    span,
                    rule.entryTerm(),
                    rule.kind(),
                    rule.replacement(),
                    rule.severity(),
                    titleForKind(rule.kind()),
                    explanationFor(rule),
                    conflict));
        }
        return result;
    }

    private static boolean hasSpanConflict(List<RawHit> raw, int start, int end, String keptReplacement) {
        String keptOutcome = outcomeKey(keptReplacement);
        for (RawHit other : raw) {
            if (other.start() == start && other.end() == end) {
                if (!outcomeKey(other.rule().replacement()).equals(keptOutcome)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String outcomeKey(String replacement) {
        return replacement == null ? "\0" : replacement;
    }

    private static boolean overlaps(boolean[] occupied, int start, int end) {
        for (int i = start; i < end; i++) {
            if (occupied[i]) {
                return true;
            }
        }
        return false;
    }

    private static void markOccupied(boolean[] occupied, int start, int end) {
        for (int i = start; i < end; i++) {
            occupied[i] = true;
        }
    }

    private static String titleForKind(DictionaryKind kind) {
        return switch (kind) {
            case GLOSSARY -> TITLE_GLOSSARY;
            case STYLEGUIDE -> TITLE_STYLEGUIDE;
            case STOPWORDS -> TITLE_STOPWORDS;
        };
    }

    private static String explanationFor(CompiledGlossaryRule rule) {
        StringBuilder sb = new StringBuilder();
        if (rule.rule() != null && !rule.rule().isBlank()) {
            sb.append(rule.rule().trim());
        }
        if (rule.comment() != null && !rule.comment().isBlank()) {
            if (!sb.isEmpty()) {
                sb.append(' ');
            }
            sb.append(rule.comment().trim());
        }
        if (!sb.isEmpty()) {
            return sb.toString();
        }
        if (rule.kind() == DictionaryKind.STOPWORDS) {
            return "Это слово входит в список запретной лексики редакции.";
        }
        if (rule.replacement() != null) {
            return "По глоссарию редакции следует писать «" + rule.replacement() + "».";
        }
        return "По правилам редакции это написание не рекомендуется.";
    }
}