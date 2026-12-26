// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.publication.wordpress;

import com.digitilius.editoriallab.sources.url.SafeJsonHttpClient;
import com.digitilius.editoriallab.sources.url.SafeJsonHttpClient.JsonHttpResponse;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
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