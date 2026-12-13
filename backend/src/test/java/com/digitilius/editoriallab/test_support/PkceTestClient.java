// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.test_support;

import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HTTP client helper for the public SPA authorization code + PKCE flow against a random-port test server.
 */
public final class PkceTestClient {

    public static final String CLIENT_ID = "editorial-lab-spa";

    public static final String REDIRECT_URI = "http://localhost:3000/oauth2/callback";

    private static final Pattern CSRF_INPUT =
            Pattern.compile("name=\"_csrf\"[^>]*value=\"([^\"]+)\"");

    private final int port;
    private final ObjectMapper objectMapper;

    public PkceTestClient(int port, ObjectMapper objectMapper) {
        this.port = port;
        this.objectMapper = objectMapper;
    }

    public String obtainAccessToken(String username, String password) throws Exception {
        HttpClient browser = browser();
        String verifier = randomVerifier();
        String code = authorize(browser, verifier, username, password);
        HttpResponse<String> tokenResponse = exchangeCode(code, verifier);
        assertThat(tokenResponse.statusCode())
                .withFailMessage("Token endpoint returned %s: %s",
                        tokenResponse.statusCode(), tokenResponse.body())
                .isEqualTo(200);
        JsonNode tokens = objectMapper.readTree(tokenResponse.body());
        String accessToken = tokens.path("access_token").asString();
        assertThat(accessToken)
                .withFailMessage("Token response: %s", tokenResponse.body())
                .isNotBlank();
        return accessToken;
    }

    public HttpResponse<String> get(String path, String accessToken) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path)).GET();
        if (accessToken != null) {
            builder.header("Authorization", "Bearer " + accessToken);
        }
        return send(HttpClient.newHttpClient(), builder.build());
    }

    public HttpResponse<String> patchJson(String path, String accessToken, String jsonBody) throws Exception {
        return send(HttpClient.newHttpClient(), authorizedJsonRequest(path, accessToken, "PATCH", jsonBody));
    }

    public HttpResponse<String> putJson(String path, String accessToken, String jsonBody) throws Exception {
        return send(HttpClient.newHttpClient(), authorizedJsonRequest(path, accessToken, "PUT", jsonBody));
    }

    public HttpResponse<String> postJson(String path, String accessToken, String jsonBody) throws Exception {
        return send(HttpClient.newHttpClient(), authorizedJsonRequest(path, accessToken, "POST", jsonBody));
    }

    public HttpResponse<String> delete(String path, String accessToken) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path)).DELETE();
        if (accessToken != null) {
            builder.header("Authorization", "Bearer " + accessToken);
        }
        return send(HttpClient.newHttpClient(), builder.build());
    }

    public JsonNode readProblem(HttpResponse<String> response) throws Exception {
        return objectMapper.readTree(response.body());
    }

    private HttpRequest authorizedJsonRequest(String path, String accessToken, String method, String jsonBody) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path))
                .header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(jsonBody));
        if (accessToken != null) {
            builder.header("Authorization", "Bearer " + accessToken);
        }
        return builder.build();
    }

    private String authorize(HttpClient browser, String verifier, String username, String password)
            throws Exception {
        URI authorizeUri = authorizeUri(challenge(verifier));
        HttpResponse<String> response = send(browser, HttpRequest.newBuilder(authorizeUri).GET().build());
        if (response.statusCode() == 302 && location(response).endsWith("/as-login")) {
            login(browser, username, password);
            response = send(browser, HttpRequest.newBuilder(authorizeUri).GET().build());
        }
        assertThat(response.statusCode()).isEqualTo(302);
        String location = location(response);
        assertThat(location).startsWith(REDIRECT_URI);
        String code = UriComponentsBuilder.fromUriString(location).build()
                .getQueryParams().getFirst("code");
        assertThat(code).isNotBlank();
        return code;
    }

    private void login(HttpClient browser, String username, String password) throws Exception {
        HttpResponse<String> loginPage = send(browser, HttpRequest.newBuilder(uri("/as-login")).GET().build());
        assertThat(loginPage.statusCode()).isEqualTo(200);
        Matcher matcher = CSRF_INPUT.matcher(loginPage.body());
        assertThat(matcher.find()).isTrue();
        HttpResponse<String> login = postForm(browser, "/as-login", Map.of(
                "username", username,
                "password", password,
                "_csrf", matcher.group(1)));
        assertThat(login.statusCode()).isEqualTo(302);
    }

    private HttpResponse<String> exchangeCode(String code, String verifier) throws Exception {
        return postForm(HttpClient.newHttpClient(), "/oauth2/token", Map.of(
                "grant_type", "authorization_code",
                "client_id", CLIENT_ID,
                "code", code,
                "redirect_uri", REDIRECT_URI,
                "code_verifier", verifier));
    }

    private URI authorizeUri(String codeChallenge) throws Exception {
        return UriComponentsBuilder.fromUri(uri("/oauth2/authorize"))
                .queryParam("response_type", "code")
                .queryParam("client_id", CLIENT_ID)
                .queryParam("redirect_uri", REDIRECT_URI)
                .queryParam("scope", "api")
                .queryParam("state", "test-state")
                .queryParam("code_challenge", codeChallenge)
                .queryParam("code_challenge_method", "S256")
                .encode()
                .build()
                .toUri();
    }

    private HttpResponse<String> postForm(HttpClient client, String path, Map<String, String> form)
            throws Exception {
        String body = form.entrySet().stream()
                .map(entry -> encode(entry.getKey()) + "=" + encode(entry.getValue()))
                .reduce((left, right) -> left + "&" + right)
                .orElse("");
        HttpRequest request = HttpRequest.newBuilder(uri(path))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        return send(client, request);
    }

    private HttpResponse<String> send(HttpClient client, HttpRequest request) throws Exception {
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private static String location(HttpResponse<String> response) {
        return response.headers().firstValue("Location")
                .orElseThrow(() -> new AssertionError("Response has no Location header: " + response));
    }

    private static String randomVerifier() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String challenge(String verifier) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(digest.digest(verifier.getBytes(StandardCharsets.US_ASCII)));
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static HttpClient browser() {
        CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        return HttpClient.newBuilder()
                .cookieHandler(cookies)
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }
}