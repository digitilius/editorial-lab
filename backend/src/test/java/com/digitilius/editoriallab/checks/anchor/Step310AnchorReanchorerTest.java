// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.anchor;

import com.digitilius.editoriallab.document.DocumentTextIndex;
import com.digitilius.editoriallab.document.IntRange;
import com.digitilius.editoriallab.document.TextBlockSlice;
import com.digitilius.editoriallab.entity.AnchorStatus;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class Step310AnchorReanchorerTest {

  private static DocumentTextIndex index(String blockId, String text) {
    return new DocumentTextIndex(
        List.of(new TextBlockSlice(blockId, "paragraph", text)),
        text,
        Map.of(blockId, new IntRange(0, text.length())));
  }

  private static DocumentTextIndex twoBlocks(
      String idA, String textA, int plainBStart, String idB, String textB) {
    String plain = textA + textB;
    return new DocumentTextIndex(
        List.of(
            new TextBlockSlice(idA, "paragraph", textA),
            new TextBlockSlice(idB, "paragraph", textB)),
        plain,
        Map.of(idA, new IntRange(0, textA.length()), idB, new IntRange(plainBStart, plain.length())));
  }

  @Test
  void step1ExactRefreshesContext() {
    String blockId = "b_a000000001";
    String text = "Hello world";
    PriorAnchor prior =
        new PriorAnchor(blockId, 6, 11, "world", "Hello ", "!");
    DocumentTextIndex previous = index(blockId, text);
    DocumentTextIndex same = index(blockId, text);

    ReanchoredAnchor result = AnchorReanchorer.reanchor(prior, previous, same);

    assertThat(result.status()).isEqualTo(AnchorStatus.EXACT);
    assertThat(result.anchor().startOffset()).isEqualTo(6);
    assertThat(result.anchor().quote()).isEqualTo("world");
    assertThat(result.anchor().prefix()).endsWith("Hello ");
  }

  @Test
  void pointAnchorExactWhenContextMatches() {
    String blockId = "b_a000000001";
    String text = "ab|cd";
    int point = 2;
    String prefix = text.substring(0, point);
    String suffix = text.substring(point);
    PriorAnchor prior = new PriorAnchor(blockId, point, point, "", prefix, suffix);
    DocumentTextIndex idx = index(blockId, text);

    ReanchoredAnchor result = AnchorReanchorer.reanchor(prior, idx, idx);

    assertThat(result.status()).isEqualTo(AnchorStatus.EXACT);
    assertThat(result.anchor().startOffset()).isEqualTo(point);
  }

  @Test
  void step2RelocatesWithinBlock() {
    String blockId = "b_a000000001";
    String previousText = "foo bar baz";
    String newText = "baz foo bar";
    PriorAnchor prior = new PriorAnchor(blockId, 4, 7, "bar", "foo ", " baz");
    DocumentTextIndex previous = index(blockId, previousText);
    DocumentTextIndex next = index(blockId, newText);

    ReanchoredAnchor result = AnchorReanchorer.reanchor(prior, previous, next);

    assertThat(result.status()).isEqualTo(AnchorStatus.RELOCATED);
    assertThat(result.anchor().quote()).isEqualTo("bar");
    assertThat(newText.substring(result.anchor().startOffset(), result.anchor().endOffset()))
        .isEqualTo("bar");
  }

  @Test
  void step2PicksNearestOccurrenceWithContextTieBreak() {
    String blockId = "b_a000000001";
    String text = "x foo x foo y";
    PriorAnchor prior = new PriorAnchor(blockId, 2, 5, "foo", "x ", " x");
    DocumentTextIndex idx = index(blockId, text);

    ReanchoredAnchor result = AnchorReanchorer.reanchor(prior, idx, idx);

    assertThat(result.status()).isEqualTo(AnchorStatus.EXACT);
  }

  @Test
  void step3RelocatesToAnotherBlock() {
    String idA = "b_a000000001";
    String idB = "b_b000000002";
    String textA = "gone";
    String textB = "still has foo here";
    PriorAnchor prior = new PriorAnchor(idA, 0, 3, "foo", "", "");
    DocumentTextIndex previous = twoBlocks(idA, "foo", 3, idB, textB);
    DocumentTextIndex next = twoBlocks(idA, textA, 4, idB, textB);

    ReanchoredAnchor result = AnchorReanchorer.reanchor(prior, previous, next);

    assertThat(result.status()).isEqualTo(AnchorStatus.RELOCATED);
    assertThat(result.anchor().blockId()).isEqualTo(idB);
  }

  @Test
  void phaseAFindsPrefixQuoteSuffixNeedle() {
    String blockId = "b_a000000001";
    String text = "BEGINneedleEND";
    PriorAnchor prior = new PriorAnchor(blockId, 99, 105, "needle", "BEGIN", "END");
    DocumentTextIndex previous = index(blockId, "old");
    DocumentTextIndex next = index(blockId, text);

    ReanchoredAnchor result = AnchorReanchorer.reanchor(prior, previous, next);

    assertThat(result.status()).isEqualTo(AnchorStatus.RELOCATED);
    assertThat(text.substring(result.anchor().startOffset(), result.anchor().endOffset()))
        .isEqualTo("needle");
  }

  @Test
  void phaseCFuzzyAtTenPercentBoundary() {
    String blockId = "b_a000000001";
    String quote = "12345678901";
    String text = "xx1234567890axx";
    PriorAnchor prior = new PriorAnchor(blockId, 0, quote.length(), quote, "", "");
    DocumentTextIndex previous = index(blockId, quote);
    DocumentTextIndex next = index(blockId, text);

    ReanchoredAnchor result = AnchorReanchorer.reanchor(prior, previous, next);

    assertThat(result.status()).isEqualTo(AnchorStatus.RELOCATED);
    assertThat(result.anchor().quote()).isNotBlank();
    assertThat(BoundedLevenshtein.withinBudget(quote, result.anchor().quote(), 1)).isGreaterThanOrEqualTo(0);
  }

  @Test
  void phaseCFuzzyOverBudgetIsLost() {
    String blockId = "b_a000000001";
    String quote = "abcdefghij";
    String text = "totally different";
    PriorAnchor prior = new PriorAnchor(blockId, 0, quote.length(), quote, "", "");
    DocumentTextIndex previous = index(blockId, quote);
    DocumentTextIndex next = index(blockId, text);

    ReanchoredAnchor result = AnchorReanchorer.reanchor(prior, previous, next);

    assertThat(result.status()).isEqualTo(AnchorStatus.LOST);
  }

  @Test
  void step4LostPreservesPriorFields() {
    String blockId = "b_a000000001";
    PriorAnchor prior = new PriorAnchor(blockId, 1, 4, "xyz", "p", "s");
    DocumentTextIndex previous = index(blockId, "axyzs");
    DocumentTextIndex next = index(blockId, "nope");

    ReanchoredAnchor result = AnchorReanchorer.reanchor(prior, previous, next);

    assertThat(result.status()).isEqualTo(AnchorStatus.LOST);
    assertThat(result.anchor().blockId()).isEqualTo(blockId);
    assertThat(result.anchor().startOffset()).isEqualTo(1);
    assertThat(result.anchor().quote()).isEqualTo("xyz");
    assertThat(result.anchor().prefix()).isEqualTo("p");
  }

  @Test
  void deletedBlockAndMissingQuoteIsLost() {
    String idA = "b_a000000001";
    PriorAnchor prior = new PriorAnchor(idA, 0, 3, "foo", "", "");
    DocumentTextIndex previous = index(idA, "foo");
    DocumentTextIndex next = index("b_other00001", "bar");

    ReanchoredAnchor result = AnchorReanchorer.reanchor(prior, previous, next);

    assertThat(result.status()).isEqualTo(AnchorStatus.LOST);
    assertThat(result.anchor().blockId()).isEqualTo(idA);
  }

  @Test
  void emptyQuoteSkipsFuzzyAndLostWhenBlockGone() {
    String idA = "b_a000000001";
    PriorAnchor prior = new PriorAnchor(idA, 1, 1, "", "a", "b");
    DocumentTextIndex previous = index(idA, "ab");
    DocumentTextIndex next = index("b_other00001", "zzz");

    ReanchoredAnchor result = AnchorReanchorer.reanchor(prior, previous, next);

    assertThat(result.status()).isEqualTo(AnchorStatus.LOST);
  }

  @Test
  void boundedLevenshteinRespectsBudget() {
    assertThat(BoundedLevenshtein.withinBudget("kitten", "sitting", 3)).isGreaterThanOrEqualTo(0);
    assertThat(BoundedLevenshtein.withinBudget("kitten", "sitting", 1)).isEqualTo(-1);
  }
}