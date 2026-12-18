// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.engine;

import com.digitilius.editoriallab.checks.model.AnchorDraft;
import com.digitilius.editoriallab.checks.model.BlockResult;
import com.digitilius.editoriallab.checks.model.CheckInput;
import com.digitilius.editoriallab.checks.model.DictionarySnapshot;
import com.digitilius.editoriallab.checks.model.FindingDraft;
import com.digitilius.editoriallab.checks.model.OfficeRules;
import com.digitilius.editoriallab.checks.model.TextBlock;
import com.digitilius.editoriallab.entity.ClaimStatus;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingType;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class Step39BlockResultValidatorTest {

    private static final String BLOCK_ID = "b_p1a0000002";
    private static final String BLOCK_TEXT = "В версии 3.7 появился KRaft.";

    private final BlockResultValidator validator = new BlockResultValidator();

    @Test
    void invalidTitleIsDropped() {
        var draft = finding(FindingType.STYLE, FindingSeverity.ADVISORY, "   ", "fp-1");
        BlockResultValidator.ValidatedBlockOutput output = validate(List.of(draft));
        assertThat(output.findings()).isEmpty();
        assertThat(output.metrics().get("droppedFindings")).isEqualTo(1);
    }

    @Test
    void badOffsetsAreDropped() {
        var draft = finding(
                FindingType.STYLE,
                FindingSeverity.ADVISORY,
                "Bad anchor",
                "fp-2",
                List.of(new AnchorDraft.ByOffsets(BLOCK_ID, 100, 110)));
        BlockResultValidator.ValidatedBlockOutput output = validate(List.of(draft));
        assertThat(output.findings()).isEmpty();
        assertThat(output.metrics().get("droppedFindings")).isEqualTo(1);
    }

    @Test
    void suppressedFingerprintSkipped() {
        var draft = finding(FindingType.STYLE, FindingSeverity.ADVISORY, "Suppressed", "fp-sup");
        OfficeRules rules = new OfficeRules(null, List.of(), Set.of("fp-sup"));
        BlockResultValidator.ValidatedBlockOutput output = validate(List.of(draft), rules);
        assertThat(output.findings()).isEmpty();
        assertThat(output.metrics().get("suppressedFindings")).isEqualTo(1);
    }

    @Test
    void byQuoteMissSetsPlaceNotFound() {
        var draft = finding(
                FindingType.STYLE,
                FindingSeverity.ADVISORY,
                "Quote miss",
                "fp-quote",
                List.of(new AnchorDraft.ByQuote(BLOCK_ID, "missing text")));
        BlockResultValidator.ValidatedBlockOutput output = validate(List.of(draft));
        assertThat(output.findings()).hasSize(1);
        assertThat(output.findings().getFirst().placeNotFound()).isTrue();
        assertThat(output.findings().getFirst().anchors()).isEmpty();
    }

    private BlockResultValidator.ValidatedBlockOutput validate(List<FindingDraft> drafts) {
        return validate(drafts, new OfficeRules(null, List.of(), Set.of()));
    }

    private BlockResultValidator.ValidatedBlockOutput validate(List<FindingDraft> drafts, OfficeRules rules) {
        CheckInput input = new CheckInput(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                List.of(new TextBlock(BLOCK_ID, "paragraph", BLOCK_TEXT)),
                Set.of(),
                BLOCK_TEXT,
                null,
                rules,
                null,
                List.of(),
                null,
                null);
        return validator.validate(new BlockResult(drafts, null, null), input);
    }

    private static FindingDraft finding(
            FindingType type, FindingSeverity severity, String title, String fingerprint) {
        return finding(type, severity, title, fingerprint, List.of());
    }

    private static FindingDraft finding(
            FindingType type,
            FindingSeverity severity,
            String title,
            String fingerprint,
            List<AnchorDraft> anchors) {
        return new FindingDraft(
                type,
                severity,
                title,
                "explanation",
                anchors,
                null,
                false,
                fingerprint,
                ClaimStatus.UNVERIFIED,
                null,
                List.of());
    }
}