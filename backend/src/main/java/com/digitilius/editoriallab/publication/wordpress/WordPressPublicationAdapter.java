// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.publication.wordpress;

import com.digitilius.editoriallab.publication.adapter.PublicationAdapter;
import com.digitilius.editoriallab.publication.adapter.PublicationAdapterException;
import com.digitilius.editoriallab.publication.adapter.PublicationRequest;
import com.digitilius.editoriallab.publication.adapter.PublicationResult;
import com.digitilius.editoriallab.sources.url.SafeJsonHttpClient.JsonHttpResponse;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/** WordPress 6.x REST publisher with categories and tags. */
@Component
public class WordPressPublicationAdapter implements PublicationAdapter {

    static final String ADAPTER_TYPE = "wordpress";

    private static final String CATEGORIES_PATH = "/wp-json/wp/v2/categories";
    private static final String TAGS_PATH = "/wp-json/wp/v2/tags";

    private static final Logger log = LoggerFactory.getLogger(WordPressPublicationAdapter.class);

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
            List<Integer> categoryIds =
                    resolveTermIds(request.endpoint(), auth, request.categories(), CATEGORIES_PATH);
            List<Integer> tagIds = resolveTermIds(request.endpoint(), auth, request.tags(), TAGS_PATH);
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("title", request.title());
            payload.put("content", request.htmlBody());
            payload.put("status", "publish");
            payload.put("slug", request.slug());
            if (!categoryIds.isEmpty()) {
                payload.put("categories", categoryIds);
            }
            if (!tagIds.isEmpty()) {
                payload.put("tags", tagIds);
            }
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

    private List<Integer> resolveTermIds(URI endpoint, String auth, List<String> names, String collectionPath)
            throws PublicationAdapterException, IOException {
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (String name : names) {
            if (name != null) {
                String trimmed = name.trim();
                if (!trimmed.isEmpty()) {
                    unique.add(trimmed);
                }
            }
        }
        List<Integer> ids = new ArrayList<>();
        for (String name : unique) {
            Optional<Integer> id = resolveTermId(endpoint, auth, name, collectionPath);
            id.ifPresent(ids::add);
        }
        return ids;
    }

    private Optional<Integer> resolveTermId(URI endpoint, String auth, String name, String collectionPath)
            throws PublicationAdapterException, IOException {
        Optional<Integer> fromSearch = findExactTermId(endpoint, auth, name, collectionPath);
        if (fromSearch.isPresent()) {
            return fromSearch;
        }
        try {
            WordPressRestClient.WordPressTerm created = restClient.createTerm(endpoint, collectionPath, name, auth);
            if (created != null) {
                return Optional.of(created.id());
            }
            return findExactTermId(endpoint, auth, name, collectionPath);
        } catch (WordPressRestClient.TermRequestFailedException exception) {
            return handleTermFailure(exception.statusCode(), name);
        }
    }

    private Optional<Integer> findExactTermId(URI endpoint, String auth, String name, String collectionPath)
            throws PublicationAdapterException, IOException {
        try {
            List<WordPressRestClient.WordPressTerm> found =
                    restClient.searchTerms(endpoint, collectionPath, name, auth);
            for (WordPressRestClient.WordPressTerm term : found) {
                if (name.equalsIgnoreCase(WordPressRestClient.decodeHtmlEntities(term.name()))) {
                    return Optional.of(term.id());
                }
            }
            return Optional.empty();
        } catch (WordPressRestClient.TermRequestFailedException exception) {
            return handleTermFailure(exception.statusCode(), name);
        }
    }

    /** Permanent client errors skip the term; transient errors fail publication before post create. */
    private Optional<Integer> handleTermFailure(int status, String termName)
            throws PublicationAdapterException {
        if (status == 408 || status == 429 || status >= 500) {
            throw retryable("WordPress term request HTTP " + status);
        }
        if (status == 401 || status == 403 || (status >= 400 && status < 500)) {
            log.warn(
                    "Skipping publication term due to HTTP {} (name length {})",
                    status,
                    termName == null ? 0 : termName.length());
            return Optional.empty();
        }
        log.warn("Skipping publication term due to unexpected HTTP {}", status);
        return Optional.empty();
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