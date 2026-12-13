// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.test_support;

import org.junit.jupiter.api.Test;

import javax.net.ssl.SSLSession;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The validator itself must fail on everything the contract does not allow; otherwise the contract response tests
 * would pass vacuously.
 */
class OpenApiResponseValidatorTest {

    private static final String ARTICLE_PATH = "/articles/6f9619ff-8b86-d011-b42d-00c04fc964ff";
    private static final String NOT_FOUND = "{\"title\":\"Not Found\",\"status\":404,\"code\":\"NOT_FOUND\"}";
    private static final String PROBLEM_JSON = "application/problem+json";

    @Test
    void acceptsDocumentedProblemResponse() {
        assertThatCode(() -> OpenApiResponseValidator.assertValidGet(
                ARTICLE_PATH, response(404, PROBLEM_JSON, NOT_FOUND))).doesNotThrowAnyException();
    }

    @Test
    void acceptsNotImplementedOnAnyOperation() {
        String body = "{\"title\":\"Not Implemented\",\"status\":501,\"code\":\"NOT_IMPLEMENTED\"}";
        assertThatCode(() -> OpenApiResponseValidator.assertValidGet(
                ARTICLE_PATH, response(501, PROBLEM_JSON, body))).doesNotThrowAnyException();
    }

    @Test
    void failsOnUndocumentedStatus() {
        assertThatThrownBy(() -> OpenApiResponseValidator.assertValidGet(
                ARTICLE_PATH, response(500, PROBLEM_JSON, NOT_FOUND)))
                .hasMessageContaining("not documented");
    }

    @Test
    void failsOnUndocumentedContentType() {
        assertThatThrownBy(() -> OpenApiResponseValidator.assertValidGet(
                ARTICLE_PATH, response(404, "application/json", NOT_FOUND)))
                .hasMessageContaining("Content type");
    }

    @Test
    void failsOnMissingRequiredProperty() {
        assertThatThrownBy(() -> OpenApiResponseValidator.assertValidGet(
                ARTICLE_PATH, response(404, PROBLEM_JSON, "{\"title\":\"Not Found\",\"status\":404}")))
                .hasMessageContaining("does not match the contract");
    }

    @Test
    void failsOnValueOutsideEnum() {
        String body = "{\"title\":\"Not Found\",\"status\":404,\"code\":\"SOMETHING_ELSE\"}";
        assertThatThrownBy(() -> OpenApiResponseValidator.assertValidGet(
                ARTICLE_PATH, response(404, PROBLEM_JSON, body)))
                .hasMessageContaining("does not match the contract");
    }

    @Test
    void failsOnBodyThatIsNotJson() {
        assertThatThrownBy(() -> OpenApiResponseValidator.assertValidGet(
                ARTICLE_PATH, response(404, PROBLEM_JSON, "not json")))
                .isInstanceOf(Throwable.class);
    }

    @Test
    void failsOnUnknownOperation() {
        assertThatThrownBy(() -> OpenApiResponseValidator.assertValidGet(
                "/no/such/path", response(200, "application/json", "{}")))
                .hasMessageContaining("no operation");
        assertThatThrownBy(() -> OpenApiResponseValidator.assertValidDelete(
                ARTICLE_PATH, response(204, null, "")))
                .hasMessageContaining("no operation");
    }

    @Test
    void failsOnBodyWhereNoneIsDocumented() {
        String entry = "/offices/6f9619ff-8b86-d011-b42d-00c04fc964ff/dictionaries/6f9619ff-8b86-d011-b42d-00c04fc964ff";
        assertThatThrownBy(() -> OpenApiResponseValidator.assertValidDelete(
                entry, response(204, "application/json", "{}")))
                .isInstanceOf(AssertionError.class);
    }

    private static HttpResponse<String> response(int status, String contentType, String body) {
        HttpHeaders headers = HttpHeaders.of(
                contentType == null ? Map.of() : Map.of("Content-Type", List.of(contentType)),
                (name, value) -> true);
        return new HttpResponse<>() {
            @Override
            public int statusCode() {
                return status;
            }

            @Override
            public HttpRequest request() {
                return null;
            }

            @Override
            public Optional<HttpResponse<String>> previousResponse() {
                return Optional.empty();
            }

            @Override
            public HttpHeaders headers() {
                return headers;
            }

            @Override
            public String body() {
                return body;
            }

            @Override
            public Optional<SSLSession> sslSession() {
                return Optional.empty();
            }

            @Override
            public URI uri() {
                return URI.create("http://localhost/api/v1");
            }

            @Override
            public HttpClient.Version version() {
                return HttpClient.Version.HTTP_1_1;
            }
        };
    }
}
