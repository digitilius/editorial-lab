// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.style;

import com.digitilius.editoriallab.checks.model.TextBlock;
import com.digitilius.editoriallab.checks.style.StyleLongSentencesEngine.ScanResult;
import com.digitilius.editoriallab.checks.style.StyleLongSentencesHit.AnchorSpan;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class Step318StyleLongSentencesEngineTest {

    private static final StyleLongSentencesConfig CONFIG = StyleLongSentencesConfig.defaults();

    @Test
    void hyphenatedWordCountsAsOne() {
        String inner = words(24) + " синхро-низация";
        assertThat(inner.split(" ")).hasSize(25);
        ScanResult scan = scanOneBlock(inner + ".");
        assertThat(scan.longSentences()).isEqualTo(1);
        assertThat(scan.hits()).isEmpty();
    }

    @Test
    void digitsCountAsWords() {
        ScanResult scan = scanOneBlock(wordsWithDigits(25) + ".");
        assertThat(scan.longSentences()).isEqualTo(1);
    }

    @Test
    void backtickTokensExcludedFromWordCount() {
        String inner = words(20) + " `слово слово слово слово слово`";
        ScanResult scan = scanOneBlock(inner + ".");
        assertThat(scan.longSentences()).isZero();
    }

    @Test
    void twentyFourWordsNotLongTwentyFiveIsLong() {
        assertThat(scanOneBlock(words(24) + ".").longSentences()).isZero();
        assertThat(scanOneBlock(words(25) + ".").longSentences()).isEqualTo(1);
    }

    @Test
    void threeLongInRowProducesOneHitWithThreeAnchors() {
        String doc = longSentence() + " " + longSentence() + " " + longSentence();
        ScanResult scan = scanOneBlock(doc);
        assertThat(scan.hits()).hasSize(1);
        assertThat(scan.hits().getFirst().anchors()).hasSize(3);
    }

    @Test
    void twoLongProducesNoHit() {
        String doc = longSentence() + " " + longSentence();
        assertThat(scanOneBlock(doc).hits()).isEmpty();
    }

    @Test
    void shortSentenceBreaksSeries() {
        String doc = longSentence() + " Коротко. " + longSentence() + " " + longSentence() + " " + longSentence();
        assertThat(scanOneBlock(doc).hits()).hasSize(1);
        assertThat(scanOneBlock(doc).hits().getFirst().anchors()).hasSize(3);
    }

    @Test
    void mediumSentenceBreaksSeries() {
        String medium = words(15) + ".";
        String doc = longSentence() + " " + medium + " " + longSentence() + " " + longSentence() + " " + longSentence();
        ScanResult scan = scanOneBlock(doc);
        assertThat(scan.hits()).hasSize(1);
        assertThat(scan.hits().getFirst().anchors()).hasSize(3);
    }

    @Test
    void seriesAcrossParagraphBlocks() {
        List<TextBlock> blocks = List.of(
                new TextBlock("b1", "paragraph", longSentence()),
                new TextBlock("b2", "paragraph", longSentence()),
                new TextBlock("b3", "paragraph", longSentence()));
        ScanResult scan = StyleLongSentencesEngine.scanDocument(blocks, CONFIG);
        assertThat(scan.hits()).hasSize(1);
        assertThat(scan.hits().getFirst().anchors().stream().map(AnchorSpan::blockId))
                .containsExactly("b1", "b2", "b3");
    }

    @Test
    void codeBlockSkippedAndDoesNotBreakSeries() {
        List<TextBlock> blocks = List.of(
                new TextBlock("b1", "paragraph", longSentence()),
                new TextBlock("c", "codeBlock", "ignored " + longSentence()),
                new TextBlock("b2", "paragraph", longSentence()),
                new TextBlock("b3", "paragraph", longSentence()));
        ScanResult scan = StyleLongSentencesEngine.scanDocument(blocks, CONFIG);
        assertThat(scan.hits()).hasSize(1);
        assertThat(scan.hits().getFirst().anchors()).hasSize(3);
    }

    @Test
    void maskedOnlySentenceSkipped() {
        ScanResult scan = scanOneBlock("`только код`");
        assertThat(scan.sentences()).isZero();
        assertThat(scan.hits()).isEmpty();
    }

    private static ScanResult scanOneBlock(String text) {
        return StyleLongSentencesEngine.scanDocument(List.of(new TextBlock("b", "paragraph", text)), CONFIG);
    }

    private static String longSentence() {
        return words(25) + ".";
    }

    private static String words(int count) {
        return String.join(" ", Collections.nCopies(count, "слово"));
    }

    private static String wordsWithDigits(int count) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < count; i++) {
            if (i > 0) {
                sb.append(' ');
            }
            sb.append(i + 1);
        }
        return sb.toString();
    }
}