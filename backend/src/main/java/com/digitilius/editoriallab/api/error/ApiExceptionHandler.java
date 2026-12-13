// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.error;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(basePackages = "com.digitilius.editoriallab.api")
public class ApiExceptionHandler {

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ProblemResponse> handleApiException(ApiException exception) {
        ProblemResponse body = ProblemResponse.of(
                exception.getCode(),
                exception.getStatus().value(),
                exception.getStatus().getReasonPhrase(),
                exception.getMessage());
        return ResponseEntity.status(exception.getStatus())
                .contentType(MediaType.parseMediaType("application/problem+json"))
                .body(body);
    }
}