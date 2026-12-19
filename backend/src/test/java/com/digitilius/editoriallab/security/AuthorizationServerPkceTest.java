// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.security;

import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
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
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration test for the public SPA client of the Jmix Authorization Server: login on the
 * authorization server login page, Authorization Code flow with PKCE (S256), access and refresh
 * tokens, silent refresh, token revocation and propagation of the user's Jmix roles to the API.
 * <p>
 * The test drives the real HTTP endpoints of a random-port server with a cookie-aware client, so the
 * security filter chains are exercised as in a browser.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
class AuthorizationServerPkceTest {

    private static final String CLIENT_ID = "editorial-lab-spa";

    private static final String REDIRECT_URI = "http://localhost:3000/oauth2/callback";

    private static final String PASSWORD = "secret";

    private static final Pattern CSRF_INPUT =
            Pattern.compile("name=\"_csrf\"[^>]*value=\"([^\"]+)\"");

    @Autowired
    DataManager dataManager;

    @Autowired
    ObjectMapper objectMapper;

    @Value("${local.server.port}")
    int port;

    String username;

    User user;

    final List<RoleAssignmentEntity> roleAssignments = new ArrayList<>();

    @BeforeEach
    void setUp() {
        username = "pkce-user-" + System.nanoTime();

        user = dataManager.create(User.class);
        user.setUsername(username);
        user.setPassword("{noop}" + PASSWORD);
        user = dataManager.save(user);

        assignRole(MemberRole.CODE, RoleAssignmentRoleType.RESOURCE);
        assignRole(IsolationRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
    }

    @AfterEach
    void tearDown() {
        roleAssignments.forEach(dataManager::remove);
        dataManager.remove(user);
    }

    @Test
    void pkceFlowIssuesTokensAndPropagatesJmixRoles() throws Exception {
        String verifier = randomVerifier();
        HttpClient browser = browser();
        String code = authorize(browser, verifier);

        HttpResponse<String> tokenResponse = exchangeCode(code, verifier);
        assertThat(tokenResponse.statusCode()).isEqualTo(200);

        JsonNode tokens = objectMapper.readTree(tokenResponse.body());
        String accessToken = tokens.path("access_token").asString();
        assertThat(accessToken).isNotBlank();
        assertThat(tokens.path("refresh_token").asString()).isNotBlank();
        assertThat(tokens.path("token_type").asString()).isEqualTo("Bearer");
        assertThat(tokens.path("scope").asString()).contains("api");

        HttpResponse<String> principal = getPrincipal(accessToken);
        assertThat(principal.statusCode()).isEqualTo(200);

        JsonNode principalBody = objectMapper.readTree(principal.body());
        assertThat(principalBody.path("username").asString()).isEqualTo(username);

        List<String> authorities = new ArrayList<>();
        principalBody.path("authorities").forEach(authority -> authorities.add(authority.asString()));
        assertThat(authorities)
                .contains("ROLE_" + MemberRole.CODE, "ROW_LEVEL_ROLE_" + IsolationRole.CODE);

        HttpResponse<String> anonymous = send(HttpClient.newHttpClient(),
                HttpRequest.newBuilder(uri("/api/test/principal")).GET().build());
        assertThat(anonymous.statusCode()).isEqualTo(401);
    }

    @Test
    void tokenRequestWithWrongCodeVerifierIsRejected() throws Exception {
        String verifier = randomVerifier();
        String code = authorize(browser(), verifier);

        HttpResponse<String> response = exchangeCode(code, randomVerifier());

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(errorCode(response)).isEqualTo("invalid_grant");
    }

    @Test
    void tokenRequestWithoutCodeVerifierIsRejected() throws Exception {
        String code = authorize(browser(), randomVerifier());

        HttpResponse<String> response = exchangeCode(code, null);

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(errorCode(response)).isEqualTo("invalid_grant");
    }

    @Test
    void authorizationRequestWithoutPkceIsRejected() throws Exception {
        HttpClient browser = browser();
        // The first request logs in and the code exchange is not needed for this test.
        String verifier = randomVerifier();
        authorize(browser, verifier);

        HttpResponse<String> response = send(browser, HttpRequest.newBuilder(authorizeUri(null)).GET().build());

        assertThat(response.statusCode()).isEqualTo(302);
        String location = location(response);
        assertThat(location).startsWith(REDIRECT_URI);
        assertThat(location).contains("error=invalid_request");
        assertThat(location).contains("code_challenge");
    }

    @Test
    void refreshRotatesTokensAndRevocationInvalidatesAccess() throws Exception {
        String verifier = randomVerifier();
        HttpClient browser = browser();
        String code = authorize(browser, verifier);

        JsonNode tokens = objectMapper.readTree(exchangeCode(code, verifier).body());
        String accessToken = tokens.path("access_token").asString();
        String refreshToken = tokens.path("refresh_token").asString();

        HttpResponse<String> refreshResponse = postForm(HttpClient.newHttpClient(), "/oauth2/token",
                Map.of("grant_type", "refresh_token",
                        "client_id", CLIENT_ID,
                        "refresh_token", refreshToken));
        assertThat(refreshResponse.statusCode()).isEqualTo(200);

        JsonNode refreshed = objectMapper.readTree(refreshResponse.body());
        String refreshedAccessToken = refreshed.path("access_token").asString();
        String refreshedRefreshToken = refreshed.path("refresh_token").asString();
        assertThat(refreshedAccessToken).isNotBlank().isNotEqualTo(accessToken);
        assertThat(refreshedRefreshToken).isNotBlank().isNotEqualTo(refreshToken);
        assertThat(getPrincipal(refreshedAccessToken).statusCode()).isEqualTo(200);

        // Token rotation: the consumed refresh token cannot be used again.
        HttpResponse<String> reusedRefresh = postForm(HttpClient.newHttpClient(), "/oauth2/token",
                Map.of("grant_type", "refresh_token",
                        "client_id", CLIENT_ID,
                        "refresh_token", refreshToken));
        assertThat(reusedRefresh.statusCode()).isEqualTo(400);
        assertThat(errorCode(reusedRefresh)).isEqualTo("invalid_grant");

        HttpResponse<String> revocation = postForm(HttpClient.newHttpClient(), "/oauth2/revoke",
                Map.of("token", refreshedAccessToken,
                        "token_type_hint", "access_token",
                        "client_id", CLIENT_ID));
        assertThat(revocation.statusCode()).isEqualTo(200);

        assertThat(getPrincipal(refreshedAccessToken).statusCode()).isEqualTo(401);
    }

    @Test
    void replayingRotatedRefreshTokenRevokesTheAuthorization() throws Exception {
        String verifier = randomVerifier();
        String code = authorize(browser(), verifier);
        JsonNode tokens = objectMapper.readTree(exchangeCode(code, verifier).body());
        String refreshToken = tokens.path("refresh_token").asString();

        JsonNode refreshed = objectMapper.readTree(refresh(refreshToken).body());
        String newAccessToken = refreshed.path("access_token").asString();
        String newRefreshToken = refreshed.path("refresh_token").asString();
        assertThat(getPrincipal(newAccessToken).statusCode()).isEqualTo(200);

        // Replaying the refresh token that the rotation replaced is rejected...
        HttpResponse<String> replay = refresh(refreshToken);
        assertThat(replay.statusCode()).isEqualTo(400);
        assertThat(errorCode(replay)).isEqualTo("invalid_grant");

        // ...and revokes the whole authorization: the tokens issued by the rotation stop working too.
        HttpResponse<String> afterReplay = refresh(newRefreshToken);
        assertThat(afterReplay.statusCode()).isEqualTo(400);
        assertThat(errorCode(afterReplay)).isEqualTo("invalid_grant");
        assertThat(getPrincipal(newAccessToken).statusCode()).isEqualTo(401);
    }

    @Test
    void concurrentRefreshWithSameTokenAllowsOnlyOneSuccess() throws Exception {
        String verifier = randomVerifier();
        String code = authorize(browser(), verifier);
        JsonNode tokens = objectMapper.readTree(exchangeCode(code, verifier).body());
        String refreshToken = tokens.path("refresh_token").asString();

        int threadCount = 8;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<HttpResponse<String>>> futures = new ArrayList<>();

        try {
            for (int i = 0; i < threadCount; i++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return postForm(HttpClient.newHttpClient(), "/oauth2/token",
                            Map.of("grant_type", "refresh_token",
                                    "client_id", CLIENT_ID,
                                    "refresh_token", refreshToken));
                }));
            }
            ready.await();
            start.countDown();

            List<HttpResponse<String>> responses = new ArrayList<>();
            for (Future<HttpResponse<String>> future : futures) {
                responses.add(future.get());
            }

            long successCount = responses.stream().filter(r -> r.statusCode() == 200).count();
            assertThat(successCount).isEqualTo(1);

            for (HttpResponse<String> response : responses) {
                assertThat(response.statusCode()).isBetween(200, 499);
                if (response.statusCode() != 200) {
                    assertThat(response.statusCode()).isEqualTo(400);
                    assertThat(errorCode(response)).isEqualTo("invalid_grant");
                }
            }

            HttpResponse<String> winner = responses.stream()
                    .filter(r -> r.statusCode() == 200)
                    .findFirst()
                    .orElseThrow();
            JsonNode refreshed = objectMapper.readTree(winner.body());
            String winnerAccessToken = refreshed.path("access_token").asString();
            String winnerRefreshToken = refreshed.path("refresh_token").asString();
            assertThat(winnerAccessToken).isNotBlank();
            assertThat(winnerRefreshToken).isNotBlank().isNotEqualTo(refreshToken);
            // A loser that reaches findByToken() only after the winner committed sees an already
            // rotated token and is treated as sequential reuse, which revokes the authorization.
            // A loser that raced inside the rotation gets invalid_grant without revocation.
            int winnerAccessStatus = getPrincipal(winnerAccessToken).statusCode();
            assertThat(winnerAccessStatus).isIn(200, 401);
            if (winnerAccessStatus == 200) {
                HttpResponse<String> nextRefresh = refresh(winnerRefreshToken);
                assertThat(nextRefresh.statusCode()).isEqualTo(200);
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void rotationKeepsTheNewRefreshTokenUsable() throws Exception {
        String verifier = randomVerifier();
        String code = authorize(browser(), verifier);
        String refreshToken = objectMapper.readTree(exchangeCode(code, verifier).body())
                .path("refresh_token").asString();

        String second = objectMapper.readTree(refresh(refreshToken).body()).path("refresh_token").asString();
        HttpResponse<String> third = refresh(second);
        assertThat(third.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(third.body()).path("refresh_token").asString()).isNotEqualTo(second);
    }

    private HttpResponse<String> refresh(String refreshToken) throws Exception {
        return postForm(HttpClient.newHttpClient(), "/oauth2/token",
                Map.of("grant_type", "refresh_token",
                        "client_id", CLIENT_ID,
                        "refresh_token", refreshToken));
    }

    private void assignRole(String roleCode, String roleType) {
        RoleAssignmentEntity assignment = dataManager.create(RoleAssignmentEntity.class);
        assignment.setUsername(username);
        assignment.setRoleCode(roleCode);
        assignment.setRoleType(roleType);
        roleAssignments.add(dataManager.save(assignment));
    }

    /**
     * Opens the authorization endpoint in the given browser session, logs in on the authorization
     * server login page when asked to and returns the authorization code.
     */
    private String authorize(HttpClient browser, String verifier) throws Exception {
        URI authorizeUri = authorizeUri(challenge(verifier));

        HttpResponse<String> response = send(browser, HttpRequest.newBuilder(authorizeUri).GET().build());
        if (response.statusCode() == 302 && location(response).endsWith("/as-login")) {
            login(browser);
            response = send(browser, HttpRequest.newBuilder(authorizeUri).GET().build());
        }

        assertThat(response.statusCode())
                .withFailMessage("Expected a redirect to the client callback, got %s: %s",
                        response.statusCode(), location(response))
                .isEqualTo(302);
        String location = location(response);
        assertThat(location).startsWith(REDIRECT_URI);

        String code = UriComponentsBuilder.fromUriString(location).build()
                .getQueryParams().getFirst("code");
        assertThat(code).isNotBlank();
        return code;
    }

    private void login(HttpClient browser) throws Exception {
        HttpResponse<String> loginPage = send(browser, HttpRequest.newBuilder(uri("/as-login")).GET().build());
        assertThat(loginPage.statusCode()).isEqualTo(200);

        Matcher matcher = CSRF_INPUT.matcher(loginPage.body());
        assertThat(matcher.find())
                .withFailMessage("The login page does not contain a CSRF token")
                .isTrue();

        HttpResponse<String> login = postForm(browser, "/as-login", Map.of(
                "username", username,
                "password", PASSWORD,
                "_csrf", matcher.group(1)));
        assertThat(login.statusCode()).isEqualTo(302);
        assertThat(location(login)).doesNotContain("error");
    }

    private HttpResponse<String> exchangeCode(String code, String verifier) throws Exception {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "authorization_code");
        form.put("client_id", CLIENT_ID);
        form.put("code", code);
        form.put("redirect_uri", REDIRECT_URI);
        if (verifier != null) {
            form.put("code_verifier", verifier);
        }
        return postForm(HttpClient.newHttpClient(), "/oauth2/token", form);
    }

    private HttpResponse<String> getPrincipal(String accessToken) throws Exception {
        return send(HttpClient.newHttpClient(), HttpRequest.newBuilder(uri("/api/test/principal"))
                .header("Authorization", "Bearer " + accessToken)
                .GET()
                .build());
    }

    private String errorCode(HttpResponse<String> response) throws Exception {
        return objectMapper.readTree(response.body()).path("error").asString();
    }

    private URI authorizeUri(String codeChallenge) {
        UriComponentsBuilder builder = UriComponentsBuilder.fromUri(uri("/oauth2/authorize"))
                .queryParam("response_type", "code")
                .queryParam("client_id", CLIENT_ID)
                .queryParam("redirect_uri", REDIRECT_URI)
                .queryParam("scope", "api")
                .queryParam("state", "test-state");
        if (codeChallenge != null) {
            builder.queryParam("code_challenge", codeChallenge)
                    .queryParam("code_challenge_method", "S256");
        }
        return builder.encode().build().toUri();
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
