// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.style;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Built-in concessive phrase patterns (comma/space tolerant). */
final class ConcessivePhrases {

    private static final Pattern DA_NO =
            Pattern.compile("(?iu)(?<![\\p{L}\\d])да\\s*,?\\s*но(?![\\p{L}\\d])");
    private static final Pattern KONECHNO_ODNAKO =
            Pattern.compile("(?iu)(?<![\\p{L}\\d])конечно\\s*,?\\s*однако(?![\\p{L}\\d])");
    private static final Pattern S_ODNOY_STORONY =
            Pattern.compile("(?iu)(?<![\\p{L}\\d])с\\s+одной\\s+стороны(?![\\p{L}\\d])");

    private ConcessivePhrases() {}

    record Match(String blockId, int start, int end) {}

    static List<Match> findAll(String blockId, String text, boolean[] inBacktick) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        List<Match> all = new ArrayList<>();
        collect(blockId, text, inBacktick, DA_NO, all);
        collect(blockId, text, inBacktick, KONECHNO_ODNAKO, all);
        collect(blockId, text, inBacktick, S_ODNOY_STORONY, all);
        all.sort((a, b) -> {
            int c = Integer.compare(a.start(), b.start());
            return c != 0 ? c : Integer.compare(a.end(), b.end());
        });
        return all;
    }

    private static void collect(
            String blockId, String text, boolean[] inBacktick, Pattern pattern, List<Match> out) {
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            int start = matcher.start();
            int end = matcher.end();
            if (insideBackticks(inBacktick, start, end)) {
                continue;
            }
            out.add(new Match(blockId, start, end));
        }
    }

    private static boolean insideBackticks(boolean[] mask, int start, int end) {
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

    static String normalizeMatchedSpan(String text, int start, int end) {
        return StyleRepeatsFingerprint.normalizeKey(text.substring(start, end).toLowerCase(Locale.ROOT));
    }
}