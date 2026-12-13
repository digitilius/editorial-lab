// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.error;

import com.digitilius.editoriallab.document.DocumentErrorCode;
import com.digitilius.editoriallab.document.DocumentValidationDetail;
import com.digitilius.editoriallab.document.DocumentValidationException;
import com.digitilius.editoriallab.security.NotAuthenticatedException;
import com.digitilius.editoriallab.security.NotOfficeMemberException;
import com.digitilius.editoriallab.service.ArticleNotFoundException;
import com.digitilius.editoriallab.service.DraftConflictException;
import com.digitilius.editoriallab.service.VersionNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.List;

@RestControllerAdvice(basePackages = "com.digitilius.editoriallab.api")
public class ApiExceptionHandler {

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ProblemResponse> handleApiException(ApiException exception) {
        return problem(exception.getStatus(), ProblemResponse.of(
                exception.getCode(),
                exception.getStatus().value(),
                exception.getStatus().getReasonPhrase(),
                exception.getMessage()));
    }

    @ExceptionHandler(ArticleNotFoundException.class)
    ResponseEntity<ProblemResponse> handleArticleNotFound(ArticleNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, ProblemResponse.of(
                ErrorCode.NOT_FOUND,
                HttpStatus.NOT_FOUND.value(),
                HttpStatus.NOT_FOUND.getReasonPhrase(),
                exception.getMessage()));
    }

    @ExceptionHandler(VersionNotFoundException.class)
    ResponseEntity<ProblemResponse> handleVersionNotFound(VersionNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, ProblemResponse.of(
                ErrorCode.NOT_FOUND,
                HttpStatus.NOT_FOUND.value(),
                HttpStatus.NOT_FOUND.getReasonPhrase(),
                exception.getMessage()));
    }

    @ExceptionHandler(DraftConflictException.class)
    ResponseEntity<ProblemResponse> handleDraftConflict(DraftConflictException exception) {
        ErrorCode code = switch (exception.getReason()) {
            case NOT_ASSIGNEE -> ErrorCode.NOT_ASSIGNEE;
            case STALE_REVISION -> ErrorCode.STALE_REVISION;
        };
        return problem(HttpStatus.CONFLICT, ProblemResponse.of(
                code,
                HttpStatus.CONFLICT.value(),
                HttpStatus.CONFLICT.getReasonPhrase(),
                exception.getMessage()));
    }

    @ExceptionHandler(DocumentValidationException.class)
    ResponseEntity<ProblemResponse> handleDocumentValidation(DocumentValidationException exception) {
        ErrorCode code = toErrorCode(exception.getCode());
        List<ProblemFieldError> errors = exception.getDetails().stream()
                .map(ApiExceptionHandler::toFieldError)
                .toList();
        ProblemResponse body = ProblemResponse.of(
                code,
                HttpStatus.UNPROCESSABLE_ENTITY.value(),
                HttpStatus.UNPROCESSABLE_ENTITY.getReasonPhrase(),
                exception.getMessage(),
                errors.isEmpty() ? null : errors);
        return problem(HttpStatus.UNPROCESSABLE_ENTITY, body);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<ProblemResponse> handleIllegalArgument(IllegalArgumentException exception) {
        return problem(HttpStatus.BAD_REQUEST, ProblemResponse.of(
                ErrorCode.VALIDATION,
                HttpStatus.BAD_REQUEST.value(),
                HttpStatus.BAD_REQUEST.getReasonPhrase(),
                exception.getMessage()));
    }

    @ExceptionHandler(NotAuthenticatedException.class)
    ResponseEntity<ProblemResponse> handleNotAuthenticated(NotAuthenticatedException exception) {
        return problem(HttpStatus.UNAUTHORIZED, ProblemResponse.of(
                ErrorCode.UNAUTHENTICATED,
                HttpStatus.UNAUTHORIZED.value(),
                HttpStatus.UNAUTHORIZED.getReasonPhrase(),
                exception.getMessage()));
    }

    @ExceptionHandler(NotOfficeMemberException.class)
    ResponseEntity<ProblemResponse> handleNotOfficeMember(NotOfficeMemberException exception) {
        return problem(HttpStatus.FORBIDDEN, ProblemResponse.of(
                ErrorCode.NO_MEMBERSHIP,
                HttpStatus.FORBIDDEN.value(),
                HttpStatus.FORBIDDEN.getReasonPhrase(),
                exception.getMessage()));
    }

    @ExceptionHandler({AccessDeniedException.class, io.jmix.core.security.AccessDeniedException.class})
    ResponseEntity<ProblemResponse> handleAccessDenied(RuntimeException exception) {
        String message = exception.getMessage();
        return problem(HttpStatus.FORBIDDEN, ProblemResponse.of(
                ErrorCode.ROLE_REQUIRED,
                HttpStatus.FORBIDDEN.value(),
                HttpStatus.FORBIDDEN.getReasonPhrase(),
                message));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ProblemResponse> handleMethodArgumentNotValid(MethodArgumentNotValidException exception) {
        String detail = exception.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .orElse("Request validation failed");
        return problem(HttpStatus.BAD_REQUEST, ProblemResponse.of(
                ErrorCode.VALIDATION,
                HttpStatus.BAD_REQUEST.value(),
                HttpStatus.BAD_REQUEST.getReasonPhrase(),
                detail));
    }

    private static ErrorCode toErrorCode(DocumentErrorCode code) {
        return switch (code) {
            case VALIDATION -> ErrorCode.VALIDATION;
            case UNKNOWN_NODE -> ErrorCode.UNKNOWN_NODE;
            case SCHEMA_VERSION -> ErrorCode.SCHEMA_VERSION;
        };
    }

    private static ProblemFieldError toFieldError(DocumentValidationDetail detail) {
        return new ProblemFieldError(detail.pointer(), detail.message());
    }

    private static ResponseEntity<ProblemResponse> problem(HttpStatus status, ProblemResponse body) {
        return ResponseEntity.status(status)
                .contentType(MediaType.parseMediaType("application/problem+json"))
                .body(body);
    }
}