// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.guard;

import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckRunStatus;
import com.digitilius.editoriallab.entity.ClaimStatus;
import com.digitilius.editoriallab.entity.AuthorKind;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingType;
import com.digitilius.editoriallab.entity.TextVersion;
import java.util.EnumSet;
import java.util.Set;
import org.springframework.lang.Nullable;

/**
 * Normative transition table from {@code docs/model/states-and-checks.md}: pure predicates and specs,
 * no I/O. Includes ASSIGNMENT→DRAFT ({@code tWriter} completion) guards separate from finding-guarded
 * review transitions.
 */
public final class TransitionRules {

    private static final Set<FindingType> CLOSE_MEANING_MANDATORY_TYPES =
            EnumSet.of(FindingType.REQUIREMENT, FindingType.GAP, FindingType.COMMENT);

    @FunctionalInterface
    interface FindingPredicate {

        boolean blocks(Finding finding);
    }

    @FunctionalInterface
    interface RunPredicate {

        boolean blocks(CheckRun run);
    }

    public record TransitionSpec(
            boolean checksFindings,
            boolean checksRuns,
            boolean checksWave,
            int wave,
            boolean overrideAllowed,
            FindingPredicate findingPredicate,
            RunPredicate runPredicate) {}

    private TransitionRules() {}

    /**
     * ASSIGNMENT → DRAFT: agent-committed text on {@code currentVersion}, or author take-over.
     */
    public static boolean canLeaveAssignmentToDraft(@Nullable TextVersion currentVersion, boolean viaTakeOver) {
        return viaTakeOver || hasAgentVersionOne(currentVersion);
    }

    public static boolean hasAgentVersionOne(@Nullable TextVersion version) {
        return version != null && version.getAuthorKind() == AuthorKind.AGENT;
    }

    public static TransitionSpec spec(GuardedTransition transition) {
        return switch (transition) {
            case CLOSE_MEANING -> new TransitionSpec(
                    true,
                    false,
                    true,
                    1,
                    true,
                    TransitionRules::closeMeaningFindingBlocks,
                    (run) -> false);
            case READY -> new TransitionSpec(
                    true,
                    true,
                    true,
                    2,
                    true,
                    TransitionRules::readyFindingBlocks,
                    TransitionRules::readyRunBlocks);
            case PUBLISH -> new TransitionSpec(
                    false,
                    false,
                    false,
                    0,
                    false,
                    (f) -> false,
                    (r) -> false);
            case PROOFREAD_APPROVE -> new TransitionSpec(
                    true,
                    false,
                    true,
                    1,
                    true,
                    TransitionRules::closeMeaningFindingBlocks,
                    (run) -> false);
            case RELEASE_APPROVE -> new TransitionSpec(
                    true,
                    true,
                    true,
                    1,
                    true,
                    TransitionRules::readyFindingBlocks,
                    TransitionRules::readyRunBlocks);
        };
    }

    public static boolean isFindingBlocking(GuardedTransition transition, Finding finding) {
        TransitionSpec spec = spec(transition);
        if (!spec.checksFindings()) {
            return false;
        }
        return spec.findingPredicate().blocks(finding);
    }

    public static boolean isRunBlocking(GuardedTransition transition, CheckRun run) {
        TransitionSpec spec = spec(transition);
        if (!spec.checksRuns()) {
            return false;
        }
        return spec.runPredicate().blocks(run);
    }

    private static boolean closeMeaningFindingBlocks(Finding finding) {
        if (finding.getStatus() == null || !finding.getStatus().isOpen()) {
            return false;
        }
        if (finding.getSeverity() != FindingSeverity.MANDATORY) {
            return false;
        }
        FindingType type = finding.getType();
        return type != null && CLOSE_MEANING_MANDATORY_TYPES.contains(type);
    }

    private static boolean readyFindingBlocks(Finding finding) {
        if (finding.getStatus() == null || !finding.getStatus().isOpen()) {
            return false;
        }
        if (finding.getSeverity() == FindingSeverity.MANDATORY) {
            return true;
        }
        return finding.getType() == FindingType.FACT
                && finding.getClaimStatus() == ClaimStatus.LIKELY_FALSE;
    }

    private static boolean readyRunBlocks(CheckRun run) {
        CheckRunStatus status = run.getStatus();
        return status == CheckRunStatus.FAILED || status == CheckRunStatus.OUTDATED;
    }
}