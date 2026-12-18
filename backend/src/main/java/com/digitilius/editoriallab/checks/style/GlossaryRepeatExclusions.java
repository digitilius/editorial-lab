// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.style;

import com.digitilius.editoriallab.checks.glossary.GlossaryVariants;
import com.digitilius.editoriallab.checks.model.DictionaryEntrySnapshot;
import com.digitilius.editoriallab.checks.model.DictionarySnapshot;
import com.digitilius.editoriallab.entity.DictionaryKind;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Glossary-only repeat exclusions (single-word global, multi-word in phrase context). */
public final class GlossaryRepeatExclusions {

    public record Index(Set<String> singleWords, List<PhrasePattern> phrases) {}

    public record PhrasePattern(List<String> words) {}

    private GlossaryRepeatExclusions() {}

    public static Index compile(List<DictionarySnapshot> dictionaries) {
        Set<String> singles = new HashSet<>();
        List<PhrasePattern> phrases = new ArrayList<>();
        if (dictionaries == null) {
            return new Index(Set.copyOf(singles), List.copyOf(phrases));
        }
        for (DictionarySnapshot dict : dictionaries) {
            if (dict.kind() != DictionaryKind.GLOSSARY) {
                continue;
            }
            for (DictionaryEntrySnapshot entry : dict.entries()) {
                collectTriggers(entry, singles, phrases);
            }
        }
        return new Index(Set.copyOf(singles), List.copyOf(phrases));
    }

    private static void collectTriggers(
            DictionaryEntrySnapshot entry, Set<String> singles, List<PhrasePattern> phrases) {
        List<String> forms = new ArrayList<>();
        addForm(forms, entry.term());
        addForm(forms, entry.preferred());
        for (String variant : GlossaryVariants.parseVariants(entry.variants())) {
            addForm(forms, variant);
        }
        for (String form : forms) {
            List<String> tokens = tokenizePhrase(form);
            if (tokens.isEmpty()) {
                continue;
            }
            if (tokens.size() == 1) {
                singles.add(tokens.getFirst());
            } else {
                phrases.add(new PhrasePattern(tokens));
            }
        }
    }

    private static void addForm(List<String> forms, String value) {
        if (value == null) {
            return;
        }
        String trimmed = value.trim();
        if (!trimmed.isEmpty()) {
            forms.add(trimmed);
        }
    }

    private static List<String> tokenizePhrase(String phrase) {
        String[] raw = phrase.split("\\s+");
        List<String> tokens = new ArrayList<>();
        for (String part : raw) {
            if (part.isEmpty()) {
                continue;
            }
            String normalized = RepeatTokenizer.normalizeToken(part);
            if (!normalized.isEmpty()) {
                tokens.add(normalized);
            }
        }
        return tokens;
    }

    /** True when this token index should not count for repeats. */
    public static boolean isExcluded(Index index, List<RepeatTokenizer.WordSpan> words, int wordIndex) {
        if (wordIndex < 0 || wordIndex >= words.size()) {
            return true;
        }
        String norm = words.get(wordIndex).normalized();
        if (index.singleWords().contains(norm)) {
            return true;
        }
        for (PhrasePattern phrase : index.phrases()) {
            int size = phrase.words().size();
            if (size <= 1) {
                continue;
            }
            for (int start = Math.max(0, wordIndex - size + 1); start <= wordIndex; start++) {
                if (start + size > words.size()) {
                    continue;
                }
                boolean match = true;
                for (int j = 0; j < size; j++) {
                    if (!words.get(start + j).normalized().equals(phrase.words().get(j))) {
                        match = false;
                        break;
                    }
                }
                if (match) {
                    return true;
                }
            }
        }
        return false;
    }

    public static boolean countsForRepeat(Index index, RepeatTokenizer.WordSpan span, List<RepeatTokenizer.WordSpan> all, int idx) {
        if (!RepeatTokenizer.isSignificant(span.normalized(), 4)) {
            return false;
        }
        return !isExcluded(index, all, idx);
    }
}