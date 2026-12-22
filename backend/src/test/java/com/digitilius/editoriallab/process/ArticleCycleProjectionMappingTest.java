// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.WorkActionType;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Optional;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class ArticleCycleProjectionMappingTest {

    @ParameterizedTest
    @MethodSource("actionTypeCases")
    void actionTypeOf(String taskKey, Optional<WorkActionType> expected) {
        assertThat(ArticleCycleProcess.actionTypeOf(taskKey)).isEqualTo(expected);
    }

    @ParameterizedTest
    @MethodSource("activeStateCases")
    void stateOfActiveTask(String taskKey, Optional<ArticleState> expected) {
        assertThat(ArticleCycleProcess.stateOfActiveTask(taskKey)).isEqualTo(expected);
    }

    @ParameterizedTest
    @MethodSource("endStateCases")
    void stateOfEndEvent(String endId, Optional<ArticleState> expected) {
        assertThat(ArticleCycleProcess.stateOfEndEvent(endId)).isEqualTo(expected);
    }

    static Stream<Arguments> actionTypeCases() {
        return Stream.of(
                Arguments.of(ArticleCycleProcess.TASK_WRITER, Optional.of(WorkActionType.WRITE)),
                Arguments.of(ArticleCycleProcess.TASK_DRAFT, Optional.of(WorkActionType.SELF_CHECK)),
                Arguments.of(ArticleCycleProcess.TASK_REVIEW, Optional.of(WorkActionType.REVIEW)),
                Arguments.of(ArticleCycleProcess.TASK_VERIFY, Optional.of(WorkActionType.CLOSE_MEANING)),
                Arguments.of(ArticleCycleProcess.TASK_RELEASE, Optional.of(WorkActionType.RELEASE)),
                Arguments.of("unknown", Optional.empty()));
    }

    static Stream<Arguments> activeStateCases() {
        return Stream.of(
                Arguments.of(ArticleCycleProcess.TASK_WRITER, Optional.of(ArticleState.ASSIGNMENT)),
                Arguments.of(ArticleCycleProcess.TASK_DRAFT, Optional.of(ArticleState.DRAFT)),
                Arguments.of(ArticleCycleProcess.TASK_REVIEW, Optional.of(ArticleState.REVIEW)),
                Arguments.of(ArticleCycleProcess.TASK_VERIFY, Optional.of(ArticleState.MEANING_CLOSED)),
                Arguments.of(ArticleCycleProcess.TASK_RELEASE, Optional.of(ArticleState.READY_TO_RELEASE)),
                Arguments.of("stWave1", Optional.empty()));
    }

    static Stream<Arguments> endStateCases() {
        return Stream.of(
                Arguments.of(ArticleCycleProcess.END_PUBLISHED, Optional.of(ArticleState.PUBLISHED)),
                Arguments.of(ArticleCycleProcess.END_REJECTED, Optional.of(ArticleState.REJECTED)),
                Arguments.of(ArticleCycleProcess.LEGACY_END_FIRST_SLICE, Optional.of(ArticleState.MEANING_CLOSED)),
                Arguments.of("endUnknown", Optional.empty()),
                Arguments.of("", Optional.empty()),
                Arguments.of(null, Optional.empty()));
    }
}