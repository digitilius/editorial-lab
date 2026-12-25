// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.WorkActionType;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Optional;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class ProcessTaskMappingsTest {

    @ParameterizedTest
    @MethodSource("mappingCases")
    void actionTypeOf(String processKey, String taskKey, Optional<WorkActionType> expected) {
        assertThat(ProcessTaskMappings.actionTypeOf(processKey, taskKey)).isEqualTo(expected);
    }

    static Stream<Arguments> mappingCases() {
        return Stream.of(
                Arguments.of(ArticleCycleProcess.PROCESS_KEY, ArticleCycleProcess.TASK_DRAFT,
                        Optional.of(WorkActionType.SELF_CHECK)),
                Arguments.of(DigestCycleProcess.PROCESS_KEY, DigestCycleProcess.TASK_SELECT,
                        Optional.of(WorkActionType.DIGEST_SELECT)),
                Arguments.of(TranslationCycleProcess.PROCESS_KEY, TranslationCycleProcess.TASK_PROOFREAD,
                        Optional.of(WorkActionType.PROOFREAD)),
                Arguments.of(TranslationCycleProcess.PROCESS_KEY, TranslationCycleProcess.TASK_RELEASE,
                        Optional.of(WorkActionType.RELEASE)),
                Arguments.of(GlossaryTermApprovalProcess.PROCESS_KEY, GlossaryTermApprovalProcess.TASK_APPROVE_TERM,
                        Optional.of(WorkActionType.GLOSSARY_REVIEW)),
                Arguments.of("unknownProcess", "tDraft", Optional.empty()));
    }
}