// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.error;

import com.digitilius.editoriallab.process.TransitionBlockedException;
import com.digitilius.editoriallab.process.guard.Blocker;
import com.digitilius.editoriallab.process.guard.BlockerKind;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

class TransitionBlockedHandlerTest {

    @Test
    void transitionBlockedMapsTo422WithBlockers() {
        UUID findingId = UUID.randomUUID();
        ApiExceptionHandler handler = new ApiExceptionHandler();
        TransitionBlockedException exception = new TransitionBlockedException(List.of(
                new Blocker(BlockerKind.FINDING, findingId, "Требование: проверить")));

        ResponseEntity<ProblemResponse> response = handler.handleTransitionBlocked(exception);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo(ErrorCode.TRANSITION_BLOCKED);
        assertThat(response.getBody().blockers()).hasSize(1);
        assertThat(response.getBody().blockers().getFirst().getId()).isEqualTo(findingId);
        assertThat(response.getBody().blockers().getFirst().getTitle()).isEqualTo("Требование: проверить");
    }
}
