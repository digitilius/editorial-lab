// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.security.InviteAcceptRateLimiter;
import com.digitilius.editoriallab.entity.Invite;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.PkceTestClient;
import io.jmix.core.DataManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "editorial.onboarding.invite-accept.rate-limit.max-attempts=5",
        "editorial.onboarding.invite-accept.rate-limit.window=10m"
})
class InvitesSecurityAndApiTest {

    private static final String PASSWORD = "api-invite-pass-99";

    @Autowired
    DataManager dataManager;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    InviteAcceptRateLimiter rateLimiter;

    @Value("${local.server.port}")
    int port;

    PkceTestClient client;
    final List<Invite> invites = new ArrayList<>();
    final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void setUp() {
        rateLimiter.clear();
        client = new PkceTestClient(port, objectMapper);
    }

    @AfterEach
    void tearDown() {
        rateLimiter.clear();
        for (Invite invite : invites) {
            if (invite.getId() != null) {
                List<java.util.UUID> officeIds = jdbcTemplate.queryForList(
                        "select OFFICE_ID from EDITLAB_INVITE_REDEMPTION where INVITE_ID = ?",
                        java.util.UUID.class, invite.getId());
                List<String> usernames = jdbcTemplate.queryForList(
                        "select u.USERNAME from EDITLAB_USER u join EDITLAB_INVITE_REDEMPTION r on r.USER_ID = u.ID where r.INVITE_ID = ?",
                        String.class, invite.getId());
                jdbcTemplate.update("delete from EDITLAB_INVITE_REDEMPTION where INVITE_ID = ?", invite.getId());
                for (java.util.UUID officeId : officeIds) {
                    jdbcTemplate.update("update EDITLAB_EDITORIAL_OFFICE set DEMO_ARTICLE_ID = null, CREATED_FROM_INVITE_ID = null where ID = ?", officeId);
                    jdbcTemplate.update("update EDITLAB_ARTICLE set CURRENT_VERSION_ID = null where OFFICE_ID = ?", officeId);
                    jdbcTemplate.update("update EDITLAB_USER set DEFAULT_OFFICE_ID = null where DEFAULT_OFFICE_ID = ?", officeId);
                    jdbcTemplate.update("delete from EDITLAB_CHECK_RUN where OFFICE_ID = ?", officeId);
                    jdbcTemplate.update("delete from EDITLAB_TEXT_VERSION where OFFICE_ID = ?", officeId);
                    jdbcTemplate.update("delete from EDITLAB_EVENT where OFFICE_ID = ?", officeId);
                    jdbcTemplate.update("delete from EDITLAB_ARTICLE where OFFICE_ID = ?", officeId);
                    jdbcTemplate.update("delete from EDITLAB_OFFICE_SETTINGS where OFFICE_ID = ?", officeId);
                    jdbcTemplate.update("delete from EDITLAB_MEMBERSHIP where OFFICE_ID = ?", officeId);
                    jdbcTemplate.update("delete from EDITLAB_EDITORIAL_OFFICE where ID = ?", officeId);
                }
                for (String username : usernames) {
                    jdbcTemplate.update("delete from SEC_ROLE_ASSIGNMENT where USERNAME = ?", username);
                    jdbcTemplate.update("delete from EDITLAB_USER where USERNAME = ?", username);
                }
                jdbcTemplate.update("delete from EDITLAB_INVITE where ID = ?", invite.getId());
            }
        }
        invites.clear();
    }

    @Test
    void publicGetStatusWithoutBearer() throws Exception {
        Invite invite = createInvite();
        HttpResponse<String> response = client.get("/api/v1/invites/" + invite.getToken(), null);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue(HttpHeaders.CACHE_CONTROL).orElse(""))
                .contains("no-store");
        JsonNode body = objectMapper.readTree(response.body());
        assertThat(body.get("status").asString()).isEqualTo("VALID");
        assertThat(body.has("label")).isFalse();
        assertThat(body.has("maxUses")).isFalse();
        assertThat(body.has("usedCount")).isFalse();
    }

    @Test
    void protectedApiStillRequiresBearer() throws Exception {
        HttpResponse<String> response = client.get("/api/v1/me", null);
        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.headers().firstValue(HttpHeaders.CONTENT_TYPE).orElse(""))
                .contains("application/problem+json");
        JsonNode body = objectMapper.readTree(response.body());
        assertThat(body.get("code").asString()).isEqualTo(ErrorCode.UNAUTHENTICATED.name());
    }

    @Test
    void acceptReturns201AndValidationErrors() throws Exception {
        Invite invite = createInvite();
        String email = "api-accept-" + System.nanoTime() + "@example.com";
        String json = """
                {"name":"API User","email":"%s","password":"%s"}
                """.formatted(email, PASSWORD);
        HttpResponse<String> created = client.postJson("/api/v1/invites/" + invite.getToken() + "/accept", null, json);
        assertThat(created.statusCode()).isEqualTo(201);
        JsonNode body = objectMapper.readTree(created.body());
        assertThat(body.get("username").asString()).isEqualTo(email);
        assertThat(body.get("loginHint").asString()).isEqualTo(email);

        HttpResponse<String> badRequest = client.postJson(
                "/api/v1/invites/" + invite.getToken() + "/accept",
                null,
                "{\"name\":\"\",\"email\":\"bad\",\"password\":\"short\"}");
        assertThat(badRequest.statusCode()).isEqualTo(400);
        JsonNode problem = objectMapper.readTree(badRequest.body());
        assertThat(problem.get("code").asString()).isEqualTo(ErrorCode.VALIDATION.name());

        HttpResponse<String> notFound = client.postJson(
                "/api/v1/invites/missing-token/accept",
                null,
                json);
        assertThat(notFound.statusCode()).isEqualTo(404);

        Invite exhausted = createInvite();
        exhausted.setMaxUses(1);
        exhausted.setUsedCount(1);
        exhausted = dataManager.save(exhausted);
        invites.add(exhausted);
        HttpResponse<String> gone = client.postJson(
                "/api/v1/invites/" + exhausted.getToken() + "/accept",
                null,
                "{\"name\":\"X\",\"email\":\"gone-" + System.nanoTime() + "@example.com\",\"password\":\"" + PASSWORD + "\"}");
        assertThat(gone.statusCode()).isEqualTo(410);
        assertThat(objectMapper.readTree(gone.body()).get("code").asString())
                .isEqualTo(ErrorCode.INVITE_NOT_AVAILABLE.name());
    }

    @Test
    void rateLimitReturns429() throws Exception {
        Invite invite = createInvite();
        String path = "/api/v1/invites/" + invite.getToken() + "/accept";
        int attempts = 0;
        HttpResponse<String> last = null;
        while (attempts < 10) {
            String email = "rate-" + attempts + "-" + System.nanoTime() + "@example.com";
            String json = """
                    {"name":"Rate","email":"%s","password":"%s"}
                    """.formatted(email, PASSWORD);
            last = client.postJson(path, null, json);
            attempts++;
            if (last.statusCode() == 429) {
                break;
            }
        }
        assertThat(last).isNotNull();
        assertThat(last.statusCode()).isEqualTo(429);
        assertThat(last.headers().firstValue(HttpHeaders.CONTENT_TYPE).orElse(""))
                .contains("application/problem+json");
        assertThat(objectMapper.readTree(last.body()).get("code").asString())
                .isEqualTo(ErrorCode.RATE_LIMITED.name());

        HttpResponse<String> getStillAllowed = client.get("/api/v1/invites/" + invite.getToken(), null);
        assertThat(getStillAllowed.statusCode()).isEqualTo(200);
    }

    @Test
    void acceptedUserCanLoginWithEmailAndPassword() throws Exception {
        Invite invite = createInvite();
        String email = "login-" + System.nanoTime() + "@example.com";
        String json = """
                {"name":"Login User","email":"%s","password":"%s"}
                """.formatted(email, PASSWORD);
        HttpResponse<String> created = client.postJson(
                "/api/v1/invites/" + invite.getToken() + "/accept", null, json);
        assertThat(created.statusCode()).isEqualTo(201);

        String accessToken = client.obtainAccessToken(email, PASSWORD);
        assertThat(accessToken).isNotBlank();
    }

    @Test
    void getNotFoundStatusDoesNotLeakFields() throws Exception {
        HttpResponse<String> response = client.get("/api/v1/invites/unknown-invite-token", null);
        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode body = objectMapper.readTree(response.body());
        assertThat(body.get("status").asString()).isEqualTo("NOT_FOUND");
        assertThat(body.size()).isEqualTo(1);
    }

    private Invite createInvite() {
        Invite invite = dataManager.create(Invite.class);
        invite.setMaxUses(5);
        invite.setUsedCount(0);
        invite = dataManager.save(invite);
        invites.add(invite);
        return invite;
    }
}