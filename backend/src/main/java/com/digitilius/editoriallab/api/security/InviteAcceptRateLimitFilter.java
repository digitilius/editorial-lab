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
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Rate-limits {@code POST /api/v1/invites/{token}/accept} only. Not a Spring bean — registered on the
 * public invites security filter chain.
 */
public class InviteAcceptRateLimitFilter extends OncePerRequestFilter {

    private final InviteAcceptRateLimiter rateLimiter;
    private final ObjectMapper objectMapper;

    public InviteAcceptRateLimitFilter(InviteAcceptRateLimiter rateLimiter, ObjectMapper objectMapper) {
        this.rateLimiter = rateLimiter;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        if (isAcceptPost(request) && !rateLimiter.tryAcquire(clientKey(request))) {
            writeRateLimited(response);
            return;
        }
        filterChain.doFilter(request, response);
    }

    private static boolean isAcceptPost(HttpServletRequest request) {
        if (!"POST".equalsIgnoreCase(request.getMethod())) {
            return false;
        }
        String uri = request.getRequestURI();
        if (uri == null || !uri.startsWith("/api/v1/invites/")) {
            return false;
        }
        return uri.endsWith("/accept");
    }

    private static String clientKey(HttpServletRequest request) {
        return request.getRemoteAddr();
    }

    private void writeRateLimited(HttpServletResponse response) throws IOException {
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getOutputStream(), ProblemResponse.of(
                ErrorCode.RATE_LIMITED,
                HttpStatus.TOO_MANY_REQUESTS.value(),
                HttpStatus.TOO_MANY_REQUESTS.getReasonPhrase()));
    }
}