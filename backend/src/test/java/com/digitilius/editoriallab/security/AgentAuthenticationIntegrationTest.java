// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.security;

import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.UserKind;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.core.security.UserRepository;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.DisabledException;
import org.springframework.test.context.ActiveProfiles;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
class AgentAuthenticationIntegrationTest {

    private static final Pattern CSRF_INPUT =
            Pattern.compile("name=\"_csrf\"[^>]*value=\"([^\"]+)\"");

    private static final String PASSWORD = "secret";

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    @Value("${local.server.port}")
    int port;

    User agentUser;

    final List<RoleAssignmentEntity> roleAssignments = new ArrayList<>();

    @BeforeEach
    void setUp() {
        String username = "agent-login-" + System.nanoTime();
        agentUser = dataManager.create(User.class);
        agentUser.setUsername(username);
        agentUser.setPassword("{noop}" + PASSWORD);
        agentUser.setKind(UserKind.AGENT);
        agentUser.setActive(true);
        agentUser = dataManager.save(agentUser);

        RoleAssignmentEntity assignment = dataManager.create(RoleAssignmentEntity.class);
        assignment.setUsername(username);
        assignment.setRoleCode(MemberRole.CODE);
        assignment.setRoleType(RoleAssignmentRoleType.RESOURCE);
        roleAssignments.add(dataManager.save(assignment));
    }

    @AfterEach
    void tearDown() {
        roleAssignments.forEach(dataManager::remove);
        roleAssignments.clear();
        if (agentUser != null) {
            dataManager.remove(agentUser);
        }
    }

    @Test
    void authorizationServerLoginRejectsAgentAccounts() throws Exception {
        HttpClient browser = browser();
        HttpResponse<String> loginPage = send(browser, HttpRequest.newBuilder(uri("/as-login")).GET().build());
        assertThat(loginPage.statusCode()).isEqualTo(200);

        Matcher matcher = CSRF_INPUT.matcher(loginPage.body());
        assertThat(matcher.find()).isTrue();

        HttpResponse<String> login = postForm(browser, "/as-login", Map.of(
                "username", agentUser.getUsername(),
                "password", PASSWORD,
                "_csrf", matcher.group(1)));
        assertThat(login.statusCode()).isEqualTo(302);
        assertThat(location(login)).contains("error");
    }

    @Test
    void userRepositoryRejectsAgentAccounts() {
        assertThatThrownBy(() -> userRepository.loadUserByUsername(agentUser.getUsername()))
                .isInstanceOf(DisabledException.class);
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