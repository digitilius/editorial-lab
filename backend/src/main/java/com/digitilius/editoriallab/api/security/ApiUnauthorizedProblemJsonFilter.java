// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.security;

import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.error.ProblemResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.beans.factory.annotation.Value;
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
    private final String ssePath;

    public ApiUnauthorizedProblemJsonFilter(ObjectMapper objectMapper,
                                            @Value("${jmix.sse.path:/events}") String ssePath) {
        this.objectMapper = objectMapper;
        this.ssePath = ssePath;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain) throws ServletException, IOException {
        if (!request.getRequestURI().startsWith("/api/")) {
            filterChain.doFilter(request, response);
            return;
        }

        if (isEventStream(request)) {
            // Server-sent event streams must never be buffered: a caching wrapper would hold every frame
            // back and fix Content-Length after the first write. Only a deferred 401 is intercepted.
            UnauthorizedInterceptingResponse intercepting = new UnauthorizedInterceptingResponse(response);
            filterChain.doFilter(request, intercepting);
            if ((intercepting.unauthorizedPending() || response.getStatus() == HttpStatus.UNAUTHORIZED.value())
                    && !response.isCommitted() && response.getContentType() == null) {
                writeProblem(response);
            }
            return;
        }

        ContentCachingResponseWrapper wrapped = new ContentCachingResponseWrapper(response);
        filterChain.doFilter(request, wrapped);

        if (wrapped.getStatus() == HttpStatus.UNAUTHORIZED.value() && wrapped.getContentSize() == 0) {
            wrapped.resetBuffer();
            writeProblem(wrapped);
        }
        wrapped.copyBodyToResponse();
    }

    private void writeProblem(HttpServletResponse response) throws IOException {
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getOutputStream(), ProblemResponse.of(
                ErrorCode.UNAUTHENTICATED,
                HttpStatus.UNAUTHORIZED.value(),
                HttpStatus.UNAUTHORIZED.getReasonPhrase()));
    }

    /** Passes everything through except {@code sendError(401)}, which is deferred so a problem body can be written. */
    private static final class UnauthorizedInterceptingResponse extends HttpServletResponseWrapper {

        private boolean unauthorizedPending;

        UnauthorizedInterceptingResponse(HttpServletResponse response) {
            super(response);
        }

        boolean unauthorizedPending() {
            return unauthorizedPending;
        }

        @Override
        public void sendError(int sc) throws IOException {
            if (sc == HttpStatus.UNAUTHORIZED.value()) {
                unauthorizedPending = true;
            } else {
                super.sendError(sc);
            }
        }

        @Override
        public void sendError(int sc, String msg) throws IOException {
            if (sc == HttpStatus.UNAUTHORIZED.value()) {
                unauthorizedPending = true;
            } else {
                super.sendError(sc, msg);
            }
        }
    }

    private boolean isEventStream(HttpServletRequest request) {
        String accept = request.getHeader(HttpHeaders.ACCEPT);
        return request.getRequestURI().equals(ssePath)
                || (accept != null && accept.contains(MediaType.TEXT_EVENT_STREAM_VALUE));
    }
}
