// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.publication.wordpress;

import com.digitilius.editoriallab.publication.adapter.PublicationAdapter;
import com.digitilius.editoriallab.publication.adapter.PublicationAdapterException;
import com.digitilius.editoriallab.publication.adapter.PublicationRequest;
import com.digitilius.editoriallab.publication.adapter.PublicationResult;
import com.digitilius.editoriallab.sources.url.SafeJsonHttpClient.JsonHttpResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/**
 * WordPress 6.x REST publisher. Categories and tags are omitted in 9.14 (see track-9 plan).
 */
@Component
public class WordPressPublicationAdapter implements PublicationAdapter {

    static final String ADAPTER_TYPE = "wordpress";

    private final WordPressRestClient restClient;
    private final ObjectMapper objectMapper;

    public WordPressPublicationAdapter(WordPressRestClient restClient, ObjectMapper objectMapper) {
        this.restClient = restClient;
        this.objectMapper = objectMapper;
    }

    @Override
    public String adapterType() {
        return ADAPTER_TYPE;
    }

    @Override
    public PublicationResult publish(PublicationRequest request) throws PublicationAdapterException {
        String username = request.credentials().get("username");
        String password = request.credentials().get("applicationPassword");
        if (username == null || username.isBlank() || password == null || password.isBlank()) {
            throw permanent("WordPress credentials require username and applicationPassword");
        }
        String auth = WordPressRestClient.basicAuthHeader(username.strip(), password);
        try {
            var existing = restClient.findBySlug(request.endpoint(), request.slug(), auth);
            if (existing.isPresent()) {
                WordPressRestClient.WordPressPost post = existing.get();
                return new PublicationResult(post.id(), post.link());
            }
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("title", request.title());
            payload.put("content", request.htmlBody());
            payload.put("status", "publish");
            payload.put("slug", request.slug());
            String json = objectMapper.writeValueAsString(payload);
            JsonHttpResponse response = restClient.createPost(request.endpoint(), json, auth);
            int status = response.statusCode();
            if (status == 401 || status == 403) {
                throw permanent(sanitize(restClient.parseErrorMessage(response.body()), status));
            }
            if (status == 404) {
                throw permanent("WordPress REST endpoint not found");
            }
            if (status == 408 || status == 429 || status >= 500) {
                throw retryable("WordPress HTTP " + status);
            }
            if (status >= 400) {
                throw permanent(sanitize(restClient.parseErrorMessage(response.body()), status));
            }
            WordPressRestClient.WordPressPost created = restClient.parsePostBody(response.body());
            if (created == null) {
                throw permanent("WordPress returned an unexpected response");
            }
            return new PublicationResult(created.id(), created.link());
        } catch (PublicationAdapterException exception) {
            throw exception;
        } catch (WordPressRestClient.LookupFailedException exception) {
            int status = exception.statusCode();
            if (status == 408 || status == 429 || status >= 500) {
                throw retryable("WordPress slug lookup HTTP " + status);
            }
            throw permanent("WordPress slug lookup HTTP " + status);
        } catch (IOException | JacksonException exception) {
            throw retryable("WordPress request failed: " + exception.getMessage());
        }
    }

    private static String sanitize(String message, int status) {
        if (message == null || message.isBlank()) {
            return "WordPress HTTP " + status;
        }
        return message.length() > 300 ? message.substring(0, 300) : message;
    }

    private static PublicationAdapterException permanent(String message) {
        return new PublicationAdapterException(message, false);
    }

    private static PublicationAdapterException retryable(String message) {
        return new PublicationAdapterException(message, true);
    }
}