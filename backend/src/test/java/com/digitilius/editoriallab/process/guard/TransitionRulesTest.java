// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.guard;

import com.digitilius.editoriallab.entity.AuthorKind;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.CheckRunStatus;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.ClaimStatus;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingStatus;
import com.digitilius.editoriallab.entity.FindingType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TransitionRulesTest {

    @Test
    void closeMeaningBlocksOpenMandatoryRequirementGapComment() {
        assertFindingBlocks(GuardedTransition.CLOSE_MEANING, openMandatory(FindingType.REQUIREMENT), true);
        assertFindingBlocks(GuardedTransition.CLOSE_MEANING, openMandatory(FindingType.GAP), true);
        assertFindingBlocks(GuardedTransition.CLOSE_MEANING, openMandatory(FindingType.COMMENT), true);
    }

    @Test
    void closeMeaningIgnoresResolvedAndOtherTypes() {
        Finding resolved = openMandatory(FindingType.REQUIREMENT);
        resolved.setStatus(FindingStatus.ACCEPTED);
        assertFindingBlocks(GuardedTransition.CLOSE_MEANING, resolved, false);

        assertFindingBlocks(GuardedTransition.CLOSE_MEANING, openMandatory(FindingType.TYPOGRAPHY), false);
        assertFindingBlocks(GuardedTransition.CLOSE_MEANING, openMandatory(FindingType.RISK), false);
        assertFindingBlocks(GuardedTransition.CLOSE_MEANING, openAdvisory(FindingType.REQUIREMENT), false);
    }

    @Test
    void readyBlocksMandatoryAndLikelyFalseFact() {
        assertFindingBlocks(GuardedTransition.READY, openMandatory(FindingType.GAP), true);
        assertFindingBlocks(GuardedTransition.READY, openAdvisory(FindingType.GAP), false);

        Finding fact = openAdvisory(FindingType.FACT);
        fact.setClaimStatus(ClaimStatus.LIKELY_FALSE);
        assertFindingBlocks(GuardedTransition.READY, fact, true);
    }

    @Test
    void readyFactUnverifiedRules() {
        Finding mandatoryUnverified = openMandatory(FindingType.FACT);
        mandatoryUnverified.setClaimStatus(ClaimStatus.UNVERIFIED);
        assertFindingBlocks(GuardedTransition.READY, mandatoryUnverified, true);

        Finding advisoryUnverified = openAdvisory(FindingType.FACT);
        advisoryUnverified.setClaimStatus(ClaimStatus.UNVERIFIED);
        assertFindingBlocks(GuardedTransition.READY, advisoryUnverified, false);

        Finding resolved = openMandatory(FindingType.FACT);
        resolved.setClaimStatus(ClaimStatus.UNVERIFIED);
        resolved.setStatus(FindingStatus.REJECTED);
        assertFindingBlocks(GuardedTransition.READY, resolved, false);
    }

    @Test
    void readyRunPredicate() {
        assertRunBlocks(failedRun(), true);
        assertRunBlocks(outdatedRun(), true);
        assertRunBlocks(doneRun(), false);
        assertRunBlocks(runningRun(), false);
    }

    @Test
    void canLeaveAssignmentToDraft_requiresAgentCurrentVersionOrTakeOver() {
        assertThat(TransitionRules.canLeaveAssignmentToDraft(null, false)).isFalse();
        assertThat(TransitionRules.canLeaveAssignmentToDraft(null, true)).isTrue();

        TextVersion human = new TextVersion();
        human.setAuthorKind(AuthorKind.HUMAN);
        assertThat(TransitionRules.canLeaveAssignmentToDraft(human, false)).isFalse();
        assertThat(TransitionRules.canLeaveAssignmentToDraft(human, true)).isTrue();

        TextVersion agent = new TextVersion();
        agent.setAuthorKind(AuthorKind.AGENT);
        assertThat(TransitionRules.canLeaveAssignmentToDraft(agent, false)).isTrue();
        assertThat(TransitionRules.hasAgentVersionOne(agent)).isTrue();
    }

    @Test
    void publishNeverBlocks() {
        assertFindingBlocks(GuardedTransition.PUBLISH, openMandatory(FindingType.REQUIREMENT), false);
        assertThat(TransitionRules.isRunBlocking(GuardedTransition.PUBLISH, failedRun())).isFalse();
    }

    private static void assertFindingBlocks(GuardedTransition transition, Finding finding, boolean expected) {
        assertThat(TransitionRules.isFindingBlocking(transition, finding)).isEqualTo(expected);
    }

    private static void assertRunBlocks(CheckRun run, boolean expected) {
        assertThat(TransitionRules.isRunBlocking(GuardedTransition.READY, run)).isEqualTo(expected);
    }

    private static Finding openMandatory(FindingType type) {
        Finding finding = new Finding();
        finding.setType(type);
        finding.setSeverity(FindingSeverity.MANDATORY);
        finding.setStatus(FindingStatus.OPEN);
        return finding;
    }

    private static Finding openAdvisory(FindingType type) {
        Finding finding = new Finding();
        finding.setType(type);
        finding.setSeverity(FindingSeverity.ADVISORY);
        finding.setStatus(FindingStatus.OPEN);
        return finding;
    }

    private static CheckRun failedRun() {
        return runWithStatus(CheckRunStatus.FAILED);
    }

    private static CheckRun outdatedRun() {
        return runWithStatus(CheckRunStatus.OUTDATED);
    }

    private static CheckRun doneRun() {
        return runWithStatus(CheckRunStatus.DONE);
    }

    private static CheckRun runningRun() {
        return runWithStatus(CheckRunStatus.RUNNING);
    }

    private static CheckRun runWithStatus(CheckRunStatus status) {
        CheckRun run = new CheckRun();
        run.setCheckType(CheckType.TYPOGRAPHY);
        run.setStatus(status);
        return run;
    }
}