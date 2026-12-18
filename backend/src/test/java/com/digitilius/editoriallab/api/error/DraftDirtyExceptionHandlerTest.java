// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.error;

import com.digitilius.editoriallab.service.DraftConflictException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

class DraftDirtyExceptionHandlerTest {

    @Test
    void draftDirtyMapsTo409WithCode() {
        ApiExceptionHandler handler = new ApiExceptionHandler();

        ResponseEntity<ProblemResponse> response = handler.handleDraftConflict(
                new DraftConflictException(DraftConflictException.Reason.DRAFT_DIRTY));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo(ErrorCode.DRAFT_DIRTY);
        assertThat(response.getBody().status()).isEqualTo(409);
    }
}