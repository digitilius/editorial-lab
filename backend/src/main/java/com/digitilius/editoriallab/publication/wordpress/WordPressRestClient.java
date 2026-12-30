// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.publication.wordpress;

import com.digitilius.editoriallab.sources.url.SafeJsonHttpClient;
import com.digitilius.editoriallab.sources.url.SafeJsonHttpClient.JsonHttpResponse;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component("editlab_WordPressRestClient")
public class WordPressRestClient {

    /** Statuses searched before create; "any" needs edit rights, the explicit list works the same with auth. */
    static final String LOOKUP_STATUSES = "publish,future,draft,pending,private";

    private final SafeJsonHttpClient httpClient;
    private final ObjectMapper objectMapper;

    public WordPressRestClient(SafeJsonHttpClient httpClient, ObjectMapper objectMapper) {
        this.httpClient = httpClient;
        this.objectMapper = objectMapper;
    }

    public Optional<WordPressPost> findBySlug(URI endpoint, String slug, String authorizationHeader)
            throws IOException {
        URI url = restUrl(endpoint, "/wp-json/wp/v2/posts?slug=" + slug + "&status=" + LOOKUP_STATUSES);
        JsonHttpResponse response = httpClient.get(url, authorizationHeader);
        if (response.statusCode() >= 400) {
            // Do not fall through to create: a failed lookup could hide an existing post and duplicate it.
            throw new LookupFailedException(response.statusCode());
        }
        JsonNode array = objectMapper.readTree(response.body());
        if (!array.isArray() || array.isEmpty()) {
            return Optional.empty();
        }
        JsonNode first = array.get(0);
        return Optional.of(parsePost(first));
    }

    public JsonHttpResponse createPost(URI endpoint, String jsonBody, String authorizationHeader) throws IOException {
        URI url = restUrl(endpoint, "/wp-json/wp/v2/posts");
        return httpClient.postJson(url, jsonBody, authorizationHeader);
    }

    public List<WordPressTerm> searchTerms(URI endpoint, String collectionPath, String search, String authorizationHeader)
            throws IOException, TermRequestFailedException {
        String encoded = encodeUtf8QueryComponent(search);
        URI url = restUrl(
                endpoint, collectionPath + "?search=" + encoded + "&per_page=100");
        JsonHttpResponse response = httpClient.get(url, authorizationHeader);
        int status = response.statusCode();
        if (status >= 400) {
            throw new TermRequestFailedException(status);
        }
        JsonNode array = objectMapper.readTree(response.body());
        if (!array.isArray()) {
            return List.of();
        }
        List<WordPressTerm> terms = new ArrayList<>();
        for (JsonNode node : array) {
            WordPressTerm term = parseTerm(node);
            if (term != null) {
                terms.add(term);
            }
        }
        return terms;
    }

    /**
     * Creates a taxonomy term. On HTTP 400 {@code term_exists} with {@code data.term_id}, returns that term.
     * When the error indicates an existing term but carries no id, returns {@code null} so the caller can
     * search again.
     */
    @Nullable
    public WordPressTerm createTerm(
            URI endpoint, String collectionPath, String name, String authorizationHeader)
            throws IOException, TermRequestFailedException {
        URI url = restUrl(endpoint, collectionPath);
        String jsonBody = objectMapper.writeValueAsString(java.util.Map.of("name", name));
        JsonHttpResponse response = httpClient.postJson(url, jsonBody, authorizationHeader);
        int status = response.statusCode();
        if (status < 400) {
            return parseTerm(objectMapper.readTree(response.body()));
        }
        if (status == 400 && isTermExistsResponse(response.body())) {
            Integer existingId = termIdFromErrorBody(response.body());
            if (existingId != null) {
                return new WordPressTerm(existingId, name);
            }
            return null;
        }
        throw new TermRequestFailedException(status);
    }

    static String decodeHtmlEntities(String text) {
        if (text == null || text.isEmpty()) {
            return text == null ? "" : text;
        }
        // Decode &amp; last so that "&amp;lt;" stays the literal text "&lt;".
        return text.replace("&#039;", "'")
                .replace("&#39;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&amp;", "&");
    }

    boolean isTermExistsResponse(String json) {
        try {
            JsonNode body = objectMapper.readTree(json);
            return body.has("code") && "term_exists".equals(body.get("code").asString());
        } catch (RuntimeException exception) {
            return false;
        }
    }

    @Nullable
    Integer termIdFromErrorBody(String json) {
        try {
            JsonNode body = objectMapper.readTree(json);
            JsonNode data = body.get("data");
            if (data != null && data.has("term_id")) {
                return data.get("term_id").asInt();
            }
        } catch (RuntimeException exception) {
            return null;
        }
        return null;
    }

    @Nullable
    private WordPressTerm parseTerm(JsonNode node) {
        if (node == null || !node.has("id")) {
            return null;
        }
        String name = node.has("name") ? node.get("name").asString() : "";
        return new WordPressTerm(node.get("id").asInt(), name);
    }

    private static String encodeUtf8QueryComponent(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    @Nullable
    public WordPressPost parsePostBody(String json) throws IOException {
        JsonNode body = objectMapper.readTree(json);
        if (!body.has("id")) {
            return null;
        }
        return parsePost(body);
    }

    @Nullable
    public String parseErrorMessage(String json) {
        try {
            JsonNode body = objectMapper.readTree(json);
            return body.has("message") ? body.get("message").asString() : null;
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private WordPressPost parsePost(JsonNode node) {
        return new WordPressPost(String.valueOf(node.get("id").asInt()), node.get("link").asString());
    }

    /** Appends a REST path to the site base URL, keeping a subdirectory install path. */
    static URI restUrl(URI endpoint, String pathAndQuery) {
        String base = endpoint.toString();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return URI.create(base + pathAndQuery);
    }

    static String basicAuthHeader(String username, String applicationPassword) {
        String token = username + ":" + applicationPassword;
        return "Basic " + Base64.getEncoder().encodeToString(token.getBytes(StandardCharsets.UTF_8));
    }

    public record WordPressPost(String id, String link) {}

    public record WordPressTerm(int id, String name) {}

    /** A taxonomy term request returned an HTTP error status. */
    public static final class TermRequestFailedException extends IOException {
        private final int statusCode;

        TermRequestFailedException(int statusCode) {
            super("WordPress term request failed with HTTP " + statusCode);
            this.statusCode = statusCode;
        }

        public int statusCode() {
            return statusCode;
        }
    }

    /** The pre-create slug lookup returned an HTTP error. */
    public static final class LookupFailedException extends IOException {
        private final int statusCode;

        LookupFailedException(int statusCode) {
            super("WordPress slug lookup failed with HTTP " + statusCode);
            this.statusCode = statusCode;
        }

        public int statusCode() {
            return statusCode;
        }
    }
}