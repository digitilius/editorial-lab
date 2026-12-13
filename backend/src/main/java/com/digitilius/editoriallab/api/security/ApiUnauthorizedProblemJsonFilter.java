// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.security;

import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.error.ProblemResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Ensures unauthenticated {@code /api/**} responses return RFC 9457 problem details when the security
 * chain would otherwise emit an empty 401 body.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ApiUnauthorizedProblemJsonFilter extends OncePerRequestFilter {

    private final ObjectMapper objectMapper;

    public ApiUnauthorizedProblemJsonFilter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain) throws ServletException, IOException {
        if (!request.getRequestURI().startsWith("/api/")) {
            filterChain.doFilter(request, response);
            return;
        }

        ContentCachingResponseWrapper wrapped = new ContentCachingResponseWrapper(response);
        filterChain.doFilter(request, wrapped);

        if (wrapped.getStatus() == HttpStatus.UNAUTHORIZED.value() && wrapped.getContentSize() == 0) {
            wrapped.resetBuffer();
            wrapped.setStatus(HttpStatus.UNAUTHORIZED.value());
            wrapped.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            wrapped.setCharacterEncoding(StandardCharsets.UTF_8.name());
            objectMapper.writeValue(wrapped.getOutputStream(), ProblemResponse.of(
                    ErrorCode.UNAUTHENTICATED,
                    HttpStatus.UNAUTHORIZED.value(),
                    HttpStatus.UNAUTHORIZED.getReasonPhrase()));
        }
        wrapped.copyBodyToResponse();
    }
}