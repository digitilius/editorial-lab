// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.anchor;

import com.digitilius.editoriallab.document.DocumentTextIndex;
import com.digitilius.editoriallab.document.IntRange;
import com.digitilius.editoriallab.document.TextBlockSlice;
import com.digitilius.editoriallab.entity.AnchorStatus;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.springframework.lang.Nullable;

/** Four-step commit-time anchor relocation per {@code anchor.md}. */
public final class AnchorReanchorer {

    static final int FUZZY_MAX_QUOTE_LEN = 256;
    static final int FUZZY_MAX_BLOCK_LEN = 50_000;

    private AnchorReanchorer() {}

    public static ReanchoredAnchor reanchor(
            PriorAnchor prior, DocumentTextIndex previousIndex, DocumentTextIndex newIndex) {
        TextBlockSlice block = newIndex.blocksById().get(prior.blockId());
        if (block != null) {
            Optional<ReanchoredAnchor> exact = tryExactInBlock(prior, block);
            if (exact.isPresent()) {
                return exact.get();
            }
            Optional<ReanchoredAnchor> relocated = tryRelocateInBlock(prior, block);
            if (relocated.isPresent()) {
                return relocated.get();
            }
        }
        Optional<ReanchoredAnchor> docWide = tryRelocateInDocument(prior, previousIndex, newIndex);
        if (docWide.isPresent()) {
            return docWide.get();
        }
        return lost(prior);
    }

    private static Optional<ReanchoredAnchor> tryExactInBlock(PriorAnchor prior, TextBlockSlice block) {
        String text = block.text();
        int len = text.length();
        int s = prior.startOffset();
        int e = prior.endOffset();
        if (s < 0 || e < s || e > len) {
            return Optional.empty();
        }
        if (prior.isPoint()) {
            if (!pointContextMatches(text, s, prior.prefix(), prior.suffix())) {
                return Optional.empty();
            }
            return Optional.of(resolved(block.blockId(), s, s, "", text, AnchorStatus.EXACT));
        }
        if (!text.substring(s, e).equals(prior.quote())) {
            return Optional.empty();
        }
        return Optional.of(resolved(block.blockId(), s, e, prior.quote(), text, AnchorStatus.EXACT));
    }

    private static boolean pointContextMatches(String text, int s, String prefix, String suffix) {
        if (prefix.isEmpty() && suffix.isEmpty()) {
            return s == 0 && text.isEmpty() || !text.isEmpty();
        }
        if (!prefix.isEmpty()) {
            int ps = s - prefix.length();
            if (ps < 0 || !text.regionMatches(ps, prefix, 0, prefix.length())) {
                return false;
            }
        }
        if (!suffix.isEmpty()) {
            if (s + suffix.length() > text.length()
                    || !text.regionMatches(s, suffix, 0, suffix.length())) {
                return false;
            }
        }
        return true;
    }

    private static Optional<ReanchoredAnchor> tryRelocateInBlock(PriorAnchor prior, TextBlockSlice block) {
        String text = block.text();
        int len = text.length();
        if (prior.isPoint()) {
            String needle = prior.prefix() + prior.suffix();
            if (!needle.isEmpty()) {
                List<Integer> hits = AnchorResolver.findAllOccurrences(text, needle);
                if (hits.isEmpty()) {
                    return Optional.empty();
                }
                int start = pickBestOffsetInBlock(hits, text, prior, prior.startOffset()) + prior.prefix().length();
                return Optional.of(resolved(block.blockId(), start, start, "", text, AnchorStatus.RELOCATED));
            }
            int s = prior.startOffset();
            if (s <= len) {
                int at = Math.min(s, len);
                return Optional.of(resolved(block.blockId(), at, at, "", text, AnchorStatus.RELOCATED));
            }
            return Optional.empty();
        }

        List<Integer> hits = AnchorResolver.findAllOccurrences(text, prior.quote());
        if (hits.isEmpty()) {
            return Optional.empty();
        }
        int start = pickBestOffsetInBlock(hits, text, prior, prior.startOffset());
        int end = start + prior.quote().length();
        return Optional.of(resolved(block.blockId(), start, end, prior.quote(), text, AnchorStatus.RELOCATED));
    }

    private static Optional<ReanchoredAnchor> tryRelocateInDocument(
            PriorAnchor prior, DocumentTextIndex previousIndex, DocumentTextIndex newIndex) {
        int priorPlain = priorPlainStart(prior, previousIndex);
        Integer priorPlainBoxed = priorPlain >= 0 ? priorPlain : null;

        Optional<Candidate> phaseA = runPhaseA(prior, newIndex, priorPlainBoxed);
        if (phaseA.isPresent()) {
            return Optional.of(toReanchored(phaseA.get(), AnchorStatus.RELOCATED));
        }
        if (prior.quote().isEmpty()) {
            return Optional.empty();
        }
        Optional<Candidate> phaseB = runPhaseB(prior, newIndex, priorPlainBoxed);
        if (phaseB.isPresent()) {
            return Optional.of(toReanchored(phaseB.get(), AnchorStatus.RELOCATED));
        }
        Optional<Candidate> phaseC = runPhaseC(prior, newIndex, priorPlainBoxed);
        return phaseC.map(candidate -> toReanchored(candidate, AnchorStatus.RELOCATED));
    }

    private static Optional<Candidate> runPhaseA(
            PriorAnchor prior, DocumentTextIndex newIndex, @Nullable Integer priorPlain) {
        final String needle;
        final int quoteStartInNeedle;
        if (prior.isPoint()) {
            needle = prior.prefix() + prior.suffix();
            quoteStartInNeedle = prior.prefix().length();
            if (needle.isEmpty()) {
                return Optional.empty();
            }
        } else {
            needle = prior.prefix() + prior.quote() + prior.suffix();
            quoteStartInNeedle = prior.prefix().length();
        }
        List<Candidate> candidates = new ArrayList<>();
        for (TextBlockSlice block : newIndex.blocks()) {
            for (int match : AnchorResolver.findAllOccurrences(block.text(), needle)) {
                int start = match + quoteStartInNeedle;
                int end = start + prior.quote().length();
                candidates.add(candidate(block, start, end, prior, newIndex, priorPlain));
            }
        }
        return bestCandidate(candidates);
    }

    private static Optional<Candidate> runPhaseB(
            PriorAnchor prior, DocumentTextIndex newIndex, @Nullable Integer priorPlain) {
        List<Candidate> candidates = new ArrayList<>();
        for (TextBlockSlice block : newIndex.blocks()) {
            for (int start : AnchorResolver.findAllOccurrences(block.text(), prior.quote())) {
                int end = start + prior.quote().length();
                candidates.add(candidate(block, start, end, prior, newIndex, priorPlain));
            }
        }
        return bestCandidate(candidates);
    }

    private static Optional<Candidate> runPhaseC(
            PriorAnchor prior, DocumentTextIndex newIndex, @Nullable Integer priorPlain) {
        String quote = prior.quote();
        int qLen = quote.length();
        if (qLen == 0 || qLen > FUZZY_MAX_QUOTE_LEN) {
            return Optional.empty();
        }
        int maxDist = Math.max(1, (int) Math.floor(0.10 * qLen));
        List<Candidate> candidates = new ArrayList<>();
        for (TextBlockSlice block : newIndex.blocks()) {
            String text = block.text();
            if (text.length() > FUZZY_MAX_BLOCK_LEN) {
                continue;
            }
            fuzzyCandidatesInBlock(block, quote, maxDist, prior, newIndex, priorPlain, candidates);
        }
        return bestCandidate(candidates);
    }

    private static void fuzzyCandidatesInBlock(
            TextBlockSlice block,
            String quote,
            int maxDist,
            PriorAnchor prior,
            DocumentTextIndex newIndex,
            @Nullable Integer priorPlain,
            List<Candidate> out) {
        String text = block.text();
        int qLen = quote.length();
        int minLen = Math.max(1, qLen - maxDist);
        int maxLen = qLen + maxDist;
        int n = text.length();
        for (int start = 0; start < n; start++) {
            int bestDist = Integer.MAX_VALUE;
            int bestEnd = -1;
            for (int len = minLen; len <= maxLen && start + len <= n; len++) {
                int dist = BoundedLevenshtein.withinBudget(quote, text.substring(start, start + len), maxDist);
                if (dist >= 0 && dist < bestDist) {
                    bestDist = dist;
                    bestEnd = start + len;
                }
            }
            if (bestEnd > start) {
                out.add(candidate(block, start, bestEnd, prior, newIndex, priorPlain));
            }
        }
    }

    private static Candidate candidate(
            TextBlockSlice block,
            int start,
            int end,
            PriorAnchor prior,
            DocumentTextIndex newIndex,
            @Nullable Integer priorPlain) {
        String text = block.text();
        String matchedQuote = text.substring(start, end);
        int contextScore = contextScore(text, start, end, prior.prefix(), prior.suffix());
        int plainDist = priorPlain == null
                ? Integer.MAX_VALUE
                : Math.abs(plainStart(newIndex, block.blockId(), start) - priorPlain);
        return new Candidate(block.blockId(), start, end, matchedQuote, text, contextScore, plainDist);
    }

    private static int pickBestOffsetInBlock(
            List<Integer> starts, String text, PriorAnchor prior, int priorStartOffset) {
        return starts.stream()
                .max(Comparator.comparingInt((Integer start) -> {
                            int end = start + (prior.isPoint() ? 0 : prior.quote().length());
                            return contextScore(text, start, end, prior.prefix(), prior.suffix());
                        })
                        .thenComparing(Comparator.comparingInt((Integer start) -> -Math.abs(start - priorStartOffset)))
                        .thenComparing(Comparator.comparingInt((Integer start) -> -start)))
                .orElseThrow();
    }

    private static int contextScore(String text, int start, int end, String priorPrefix, String priorSuffix) {
        String prefixCtx = AnchorResolver.contextPrefix(text, start);
        String suffixCtx = AnchorResolver.contextSuffix(text, end);
        return longestCommonSuffix(prefixCtx, priorPrefix) + longestCommonPrefix(suffixCtx, priorSuffix);
    }

    private static int longestCommonSuffix(String a, String b) {
        int max = Math.min(a.length(), b.length());
        int i = 0;
        while (i < max && a.charAt(a.length() - 1 - i) == b.charAt(b.length() - 1 - i)) {
            i++;
        }
        return i;
    }

    private static int longestCommonPrefix(String a, String b) {
        int max = Math.min(a.length(), b.length());
        int i = 0;
        while (i < max && a.charAt(i) == b.charAt(i)) {
            i++;
        }
        return i;
    }

    private static Optional<Candidate> bestCandidate(List<Candidate> candidates) {
        if (candidates.isEmpty()) {
            return Optional.empty();
        }
        return candidates.stream()
                .max(Comparator.comparingInt(Candidate::contextScore)
                        .thenComparing(Comparator.comparingInt((Candidate c) -> -c.plainDistance()))
                        .thenComparing(Comparator.comparingInt((Candidate c) -> -c.startOffset())));
    }

    private static int plainStart(DocumentTextIndex index, String blockId, int startOffset) {
        IntRange range = index.blockRanges().get(blockId);
        return range == null ? 0 : range.start() + startOffset;
    }

    private static int priorPlainStart(PriorAnchor prior, DocumentTextIndex previousIndex) {
        IntRange range = previousIndex.blockRanges().get(prior.blockId());
        if (range == null) {
            return -1;
        }
        return range.start() + prior.startOffset();
    }

    private static ReanchoredAnchor toReanchored(Candidate c, AnchorStatus status) {
        return resolved(c.blockId(), c.startOffset(), c.endOffset(), c.quote(), c.blockText(), status);
    }

    private static ReanchoredAnchor resolved(
            String blockId, int start, int end, String quote, String text, AnchorStatus status) {
        ResolvedAnchor anchor = new ResolvedAnchor(
                blockId,
                start,
                end,
                quote,
                AnchorResolver.contextPrefix(text, start),
                AnchorResolver.contextSuffix(text, end));
        return new ReanchoredAnchor(anchor, status);
    }

    private static ReanchoredAnchor lost(PriorAnchor prior) {
        ResolvedAnchor anchor = new ResolvedAnchor(
                prior.blockId(),
                prior.startOffset(),
                prior.endOffset(),
                prior.quote(),
                prior.prefix(),
                prior.suffix());
        return new ReanchoredAnchor(anchor, AnchorStatus.LOST);
    }

    private record Candidate(
            String blockId,
            int startOffset,
            int endOffset,
            String quote,
            String blockText,
            int contextScore,
            int plainDistance) {}
}