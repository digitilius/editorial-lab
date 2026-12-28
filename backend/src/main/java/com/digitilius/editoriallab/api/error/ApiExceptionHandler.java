// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.error;

import com.digitilius.editoriallab.api.generated.model.Blocker;
import com.digitilius.editoriallab.process.OverrideReasonRequiredException;
import com.digitilius.editoriallab.process.ProcessActionException;
import com.digitilius.editoriallab.process.TransitionBlockedException;

import com.digitilius.editoriallab.document.DocumentErrorCode;
import com.digitilius.editoriallab.document.DocumentValidationDetail;
import com.digitilius.editoriallab.document.DocumentValidationException;
import com.digitilius.editoriallab.security.NotAuthenticatedException;
import com.digitilius.editoriallab.security.NotOfficeMemberException;
import com.digitilius.editoriallab.service.ArticleHasNoCommittedVersionException;
import com.digitilius.editoriallab.service.ArticleNotFoundException;
import com.digitilius.editoriallab.service.CheckRunNotFoundException;
import com.digitilius.editoriallab.service.DraftConflictException;
import com.digitilius.editoriallab.service.OutlineConflictException;
import com.digitilius.editoriallab.service.FindingConflictException;
import com.digitilius.editoriallab.service.FindingNotFoundException;
import com.digitilius.editoriallab.service.chat.ChatMessageNotFoundException;
import com.digitilius.editoriallab.service.ImportNotFoundException;
import com.digitilius.editoriallab.service.InviteNotAvailableException;
import com.digitilius.editoriallab.service.VersionNotFoundException;
import jakarta.persistence.OptimisticLockException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.multipart.MultipartException;

import java.util.List;
import java.util.regex.Pattern;

@RestControllerAdvice(basePackages = "com.digitilius.editoriallab.api")
public class ApiExceptionHandler {

    private static final Pattern ARTICLE_SOURCES_POST_PATH =
            Pattern.compile("/articles/[0-9a-fA-F\\-]{36}/sources/?");

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ProblemResponse> handleApiException(ApiException exception) {
        return problem(exception.getStatus(), ProblemResponse.of(
                exception.getCode(),
                exception.getStatus().value(),
                exception.getStatus().getReasonPhrase(),
                exception.getMessage()));
    }

    @ExceptionHandler(InviteNotAvailableException.class)
    ResponseEntity<ProblemResponse> handleInviteNotAvailable(InviteNotAvailableException exception) {
        return problem(HttpStatus.GONE, ProblemResponse.of(
                ErrorCode.INVITE_NOT_AVAILABLE,
                HttpStatus.GONE.value(),
                HttpStatus.GONE.getReasonPhrase(),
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

    @ExceptionHandler(ImportNotFoundException.class)
    ResponseEntity<ProblemResponse> handleImportNotFound(ImportNotFoundException exception) {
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

    @ExceptionHandler(CheckRunNotFoundException.class)
    ResponseEntity<ProblemResponse> handleCheckRunNotFound(CheckRunNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, ProblemResponse.of(
                ErrorCode.NOT_FOUND,
                HttpStatus.NOT_FOUND.value(),
                HttpStatus.NOT_FOUND.getReasonPhrase(),
                exception.getMessage()));
    }

    @ExceptionHandler(FindingNotFoundException.class)
    ResponseEntity<ProblemResponse> handleFindingNotFound(FindingNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, ProblemResponse.of(
                ErrorCode.NOT_FOUND,
                HttpStatus.NOT_FOUND.value(),
                HttpStatus.NOT_FOUND.getReasonPhrase(),
                exception.getMessage()));
    }

    @ExceptionHandler(ChatMessageNotFoundException.class)
    ResponseEntity<ProblemResponse> handleChatMessageNotFound(ChatMessageNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, ProblemResponse.of(
                ErrorCode.NOT_FOUND,
                HttpStatus.NOT_FOUND.value(),
                HttpStatus.NOT_FOUND.getReasonPhrase(),
                exception.getMessage()));
    }

    @ExceptionHandler(FindingConflictException.class)
    ResponseEntity<ProblemResponse> handleFindingConflict(FindingConflictException exception) {
        return problem(HttpStatus.CONFLICT, ProblemResponse.of(
                ErrorCode.CONFLICT,
                HttpStatus.CONFLICT.value(),
                HttpStatus.CONFLICT.getReasonPhrase(),
                exception.getMessage()));
    }

    @ExceptionHandler({OptimisticLockException.class, ObjectOptimisticLockingFailureException.class})
    ResponseEntity<ProblemResponse> handleOptimisticLock(RuntimeException exception) {
        return problem(HttpStatus.CONFLICT, ProblemResponse.of(
                ErrorCode.CONFLICT,
                HttpStatus.CONFLICT.value(),
                HttpStatus.CONFLICT.getReasonPhrase(),
                exception.getMessage()));
    }

    @ExceptionHandler(ArticleHasNoCommittedVersionException.class)
    ResponseEntity<ProblemResponse> handleArticleHasNoCommittedVersion(
            ArticleHasNoCommittedVersionException exception) {
        return problem(HttpStatus.CONFLICT, ProblemResponse.of(
                ErrorCode.CONFLICT,
                HttpStatus.CONFLICT.value(),
                HttpStatus.CONFLICT.getReasonPhrase(),
                exception.getMessage()));
    }

    @ExceptionHandler(DraftConflictException.class)
    ResponseEntity<ProblemResponse> handleDraftConflict(DraftConflictException exception) {
        ErrorCode code = switch (exception.getReason()) {
            case NOT_ASSIGNEE -> ErrorCode.NOT_ASSIGNEE;
            case STALE_REVISION -> ErrorCode.STALE_REVISION;
            case DRAFT_DIRTY -> ErrorCode.DRAFT_DIRTY;
        };
        return problem(HttpStatus.CONFLICT, ProblemResponse.of(
                code,
                HttpStatus.CONFLICT.value(),
                HttpStatus.CONFLICT.getReasonPhrase(),
                exception.getMessage()));
    }

    @ExceptionHandler(OutlineConflictException.class)
    ResponseEntity<ProblemResponse> handleOutlineConflict(OutlineConflictException exception) {
        return problem(HttpStatus.CONFLICT, ProblemResponse.of(
                ErrorCode.STALE_REVISION,
                HttpStatus.CONFLICT.value(),
                HttpStatus.CONFLICT.getReasonPhrase(),
                exception.getMessage()));
    }

    @ExceptionHandler(TransitionBlockedException.class)
    ResponseEntity<ProblemResponse> handleTransitionBlocked(TransitionBlockedException exception) {
        List<Blocker> blockers = exception.getBlockers().stream()
                .map(ApiExceptionHandler::toApiBlocker)
                .toList();
        return problem(HttpStatus.UNPROCESSABLE_ENTITY, ProblemResponse.withBlockers(
                ErrorCode.TRANSITION_BLOCKED,
                HttpStatus.UNPROCESSABLE_ENTITY.value(),
                HttpStatus.UNPROCESSABLE_ENTITY.getReasonPhrase(),
                exception.getMessage(),
                blockers));
    }

    @ExceptionHandler(OverrideReasonRequiredException.class)
    ResponseEntity<ProblemResponse> handleOverrideReasonRequired(OverrideReasonRequiredException exception) {
        return problem(HttpStatus.BAD_REQUEST, ProblemResponse.of(
                ErrorCode.VALIDATION,
                HttpStatus.BAD_REQUEST.value(),
                HttpStatus.BAD_REQUEST.getReasonPhrase(),
                exception.getMessage(),
                List.of(new ProblemFieldError("reason", exception.getMessage()))));
    }

    @ExceptionHandler(ProcessActionException.class)
    ResponseEntity<ProblemResponse> handleProcessAction(ProcessActionException exception) {
        HttpStatus status = exception.getReason() == ProcessActionException.Reason.ENGINE_UNAVAILABLE
                ? HttpStatus.SERVICE_UNAVAILABLE
                : HttpStatus.CONFLICT;
        ErrorCode code = switch (exception.getReason()) {
            case NOT_ASSIGNEE -> ErrorCode.NOT_ASSIGNEE;
            case ENGINE_UNAVAILABLE -> ErrorCode.ENGINE_UNAVAILABLE;
            case NOT_AVAILABLE, TAKEN -> ErrorCode.CONFLICT;
        };
        return problem(status, ProblemResponse.of(
                code,
                status.value(),
                status.getReasonPhrase(),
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

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<ProblemResponse> handleHttpMediaTypeNotSupported(
            HttpMediaTypeNotSupportedException exception, HttpServletRequest request)
            throws HttpMediaTypeNotSupportedException {
        throw exception;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemResponse> handleHttpMessageNotReadable(
            HttpMessageNotReadableException exception, HttpServletRequest request)
            throws HttpMessageNotReadableException {
        if (isArticleSourcesPost(request) && !isMultipart(request)) {
            return validationProblem("Request body is not valid JSON");
        }
        throw exception;
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ProblemResponse> handleMaxUploadSizeExceeded(
            MaxUploadSizeExceededException exception, HttpServletRequest request)
            throws MaxUploadSizeExceededException {
        if (!isArticleSourcesPost(request)) {
            throw exception;
        }
        return validationProblem("File is larger than 20 MB");
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    ResponseEntity<ProblemResponse> handleMissingServletRequestPart(
            MissingServletRequestPartException exception, HttpServletRequest request)
            throws MissingServletRequestPartException {
        if (!isArticleSourcesPost(request)) {
            throw exception;
        }
        return validationProblem("file is required");
    }

    @ExceptionHandler(MultipartException.class)
    ResponseEntity<ProblemResponse> handleMultipartException(
            MultipartException exception, HttpServletRequest request) throws MultipartException {
        if (!isArticleSourcesPost(request)) {
            throw exception;
        }
        if (exception instanceof MaxUploadSizeExceededException maxUpload) {
            return handleMaxUploadSizeExceeded(maxUpload, request);
        }
        String detail = "The multipart request could not be read";
        return validationProblem(detail);
    }

    @ExceptionHandler(OperationNotImplementedException.class)
    ResponseEntity<ProblemResponse> handleOperationNotImplemented(OperationNotImplementedException exception) {
        String detail = "Operation \"" + exception.getOperationId() + "\" is not implemented";
        return problem(HttpStatus.NOT_IMPLEMENTED, ProblemResponse.of(
                ErrorCode.NOT_IMPLEMENTED,
                HttpStatus.NOT_IMPLEMENTED.value(),
                HttpStatus.NOT_IMPLEMENTED.getReasonPhrase(),
                detail));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ProblemResponse> handleMethodArgumentNotValid(MethodArgumentNotValidException exception) {
        String detail = exception.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .orElse("Request validation failed");
        return validationProblem(detail);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    ResponseEntity<ProblemResponse> handleHandlerMethodValidation(HandlerMethodValidationException exception) {
        String detail = exception.getParameterValidationResults().stream()
                .flatMap(result -> result.getResolvableErrors().stream())
                .map(MessageSourceResolvable::getDefaultMessage)
                .findFirst()
                .or(() -> exception.getCrossParameterValidationResults().stream()
                        .map(MessageSourceResolvable::getDefaultMessage)
                        .findFirst())
                .orElse("Request validation failed");
        return validationProblem(detail);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    ResponseEntity<ProblemResponse> handleConstraintViolation(ConstraintViolationException exception) {
        String detail = exception.getConstraintViolations().stream()
                .findFirst()
                .map(ApiExceptionHandler::formatConstraintViolation)
                .orElse("Request validation failed");
        return validationProblem(detail);
    }

    private static ResponseEntity<ProblemResponse> validationProblem(String detail) {
        return problem(HttpStatus.BAD_REQUEST, ProblemResponse.of(
                ErrorCode.VALIDATION,
                HttpStatus.BAD_REQUEST.value(),
                HttpStatus.BAD_REQUEST.getReasonPhrase(),
                detail));
    }

    private static String formatConstraintViolation(ConstraintViolation<?> violation) {
        return violation.getPropertyPath() + ": " + violation.getMessage();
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

    private static Blocker toApiBlocker(com.digitilius.editoriallab.process.guard.Blocker blocker) {
        Blocker api = new Blocker();
        api.setKind(switch (blocker.kind()) {
            case FINDING -> Blocker.KindEnum.FINDING;
            case RUN -> Blocker.KindEnum.RUN;
            case REQUIREMENT -> Blocker.KindEnum.REQUIREMENT;
            case OTHER -> Blocker.KindEnum.OTHER;
        });
        if (blocker.id() != null) {
            api.setId(blocker.id());
        }
        api.setTitle(blocker.title());
        return api;
    }

    private static ResponseEntity<ProblemResponse> problem(HttpStatus status, ProblemResponse body) {
        return ResponseEntity.status(status)
                .contentType(MediaType.parseMediaType("application/problem+json"))
                .body(body);
    }

    private static boolean isMultipart(HttpServletRequest request) {
        String contentType = request.getContentType();
        return contentType != null
                && contentType.toLowerCase(java.util.Locale.ROOT).startsWith(MediaType.MULTIPART_FORM_DATA_VALUE);
    }

    private static boolean isArticleSourcesPost(HttpServletRequest request) {
        if (!"POST".equalsIgnoreCase(request.getMethod())) {
            return false;
        }
        String path = request.getRequestURI();
        if (path == null) {
            return false;
        }
        int apiIndex = path.indexOf("/api/v1");
        String suffix = apiIndex >= 0 ? path.substring(apiIndex + "/api/v1".length()) : path;
        return ARTICLE_SOURCES_POST_PATH.matcher(suffix).matches();
    }
}
