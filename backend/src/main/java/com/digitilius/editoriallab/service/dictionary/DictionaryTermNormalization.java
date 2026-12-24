// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.dictionary;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Normalized term key for dictionary entry upsert: trim, collapse internal whitespace, case-insensitive
 * ({@link Locale#ROOT}).
 */
public final class DictionaryTermNormalization {

    private static final Pattern INTERNAL_WHITESPACE = Pattern.compile("\\s+");

    private DictionaryTermNormalization() {}

    public static String normalizeKey(String term) {
        if (term == null) {
            return "";
        }
        String trimmed = term.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        return INTERNAL_WHITESPACE.matcher(trimmed).replaceAll(" ").toLowerCase(Locale.ROOT);
    }

    public static String normalizeDisplayTerm(String term) {
        if (term == null) {
            return null;
        }
        String trimmed = term.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return INTERNAL_WHITESPACE.matcher(trimmed).replaceAll(" ");
    }
}