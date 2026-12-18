// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.error;

import com.digitilius.editoriallab.service.ArticleHasNoCommittedVersionException;
import com.digitilius.editoriallab.service.CheckRunNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ArticleHasNoCommittedVersionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

  @Test
  void noCommittedVersionMapsTo409Conflict() {
    UUID articleId = UUID.randomUUID();

    ResponseEntity<ProblemResponse> response = handler.handleArticleHasNoCommittedVersion(
            new ArticleHasNoCommittedVersionException(articleId));

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(response.getBody()).isNotNull();
    assertThat(response.getBody().code()).isEqualTo(ErrorCode.CONFLICT);
    assertThat(response.getBody().status()).isEqualTo(409);
  }

  @Test
  void checkRunNotFoundMapsTo404() {
    UUID runId = UUID.randomUUID();

    ResponseEntity<ProblemResponse> response = handler.handleCheckRunNotFound(
            new CheckRunNotFoundException(runId));

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(response.getBody()).isNotNull();
    assertThat(response.getBody().code()).isEqualTo(ErrorCode.NOT_FOUND);
  }
}