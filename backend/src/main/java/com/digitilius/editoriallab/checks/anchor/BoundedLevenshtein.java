// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.anchor;

/** Banded Levenshtein distance with an early exit when the budget is exceeded. */
public final class BoundedLevenshtein {

    private BoundedLevenshtein() {}

    /**
     * Returns the edit distance when it is at most {@code maxDist}, otherwise {@code -1}.
     */
    public static int withinBudget(String left, String right, int maxDist) {
        int m = left.length();
        int n = right.length();
        if (Math.abs(m - n) > maxDist) {
            return -1;
        }
        if (m == 0) {
            return n <= maxDist ? n : -1;
        }
        if (n == 0) {
            return m <= maxDist ? m : -1;
        }

        int[] prev = new int[n + 1];
        int[] curr = new int[n + 1];
        for (int j = 0; j <= n; j++) {
            prev[j] = j;
        }

        for (int i = 1; i <= m; i++) {
            curr[0] = i;
            int rowMin = curr[0];
            char lc = left.charAt(i - 1);
            for (int j = 1; j <= n; j++) {
                int cost = lc == right.charAt(j - 1) ? 0 : 1;
                int del = prev[j] + 1;
                int ins = curr[j - 1] + 1;
                int sub = prev[j - 1] + cost;
                int v = Math.min(Math.min(del, ins), sub);
                curr[j] = v;
                rowMin = Math.min(rowMin, v);
            }
            if (rowMin > maxDist) {
                return -1;
            }
            int[] swap = prev;
            prev = curr;
            curr = swap;
        }
        int dist = prev[n];
        return dist <= maxDist ? dist : -1;
    }
}