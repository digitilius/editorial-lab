// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.events;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.security.EditorRole;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.security.OwnArticlesRole;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.PkceTestClient;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import com.digitilius.editoriallab.test_support.TestMembershipCleanup;
import com.digitilius.jmixsse.SseSubscriber;
import io.jmix.core.DataManager;
import io.jmix.core.security.SystemAuthenticator;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
class EditorialSseHostSpiTest {

    private static final String PASSWORD = "secret";

    @Autowired
    DataManager dataManager;

    @Autowired
    SystemAuthenticator systemAuthenticator;

    @Autowired
    EditorialSseHostSpi hostSpi;

    @Autowired
    OAuth2AuthorizationService authorizationService;

    @Autowired
    ObjectMapper objectMapper;

    @Value("${local.server.port}")
    int port;

    PkceTestClient client;

    final List<Object> memberships = new ArrayList<>();
    final List<Object> roleAssignments = new ArrayList<>();

    EditorialOffice office;
    User editor;

    @BeforeEach
    void setUp() {
        client = new PkceTestClient(port, objectMapper);
        office = saveOffice("sse-spi");
        editor = saveUser("sse-spi-editor");
        memberships.add(saveMembership(editor, office, MembershipRole.EDITOR));
        grantEditorRoles(editor);
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.prepareOfficeTeardown(dataManager, List.of(office));
        roleAssignments.forEach(entity -> TestMembershipCleanup.removeIgnoringMembershipRule(dataManager, entity));
        memberships.forEach(entity -> TestMembershipCleanup.removeIgnoringMembershipRule(dataManager, entity));
        TestMembershipCleanup.removeIgnoringMembershipRule(dataManager, editor);
        TestMembershipCleanup.removeIgnoringMembershipRule(dataManager, office);
    }

    @Test
    void resolveSubscriberUsesAccessTokenExpiry() throws Exception {
        String token = client.obtainAccessToken(editor.getUsername(), PASSWORD);
        OAuth2Authorization authorization = authorizationService.findByToken(token, OAuth2TokenType.ACCESS_TOKEN);
        assertThat(authorization).isNotNull();
        Instant expected = authorization.getAccessToken().getToken().getExpiresAt();
        assertThat(expected).isNotNull();

        HttpServletRequest request = authenticatedRequest(token);
        SseSubscriber subscriber = systemAuthenticator.withUser(editor.getUsername(),
                () -> hostSpi.resolveSubscriber(request));

        assertThat(subscriber).isNotNull();
        assertThat(subscriber.userId()).isEqualTo(editor.getId().toString());
        assertThat(subscriber.tenantId()).isNull();
        assertThat(subscriber.topics()).isNull();
        assertThat(subscriber.expiresAt()).isEqualTo(expected);
    }

    private static MockHttpServletRequest authenticatedRequest(String token) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/events");
        request.addHeader("Authorization", "Bearer " + token);
        return request;
    }

    private EditorialOffice saveOffice(String suffix) {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("SSE SPI " + suffix);
        office.setSlug("sse-spi-" + suffix + "-" + System.nanoTime());
        return dataManager.save(office);
    }

    private User saveUser(String prefix) {
        User user = dataManager.create(User.class);
        user.setUsername(prefix + "-" + System.nanoTime());
        user.setPassword("{noop}" + PASSWORD);
        return dataManager.save(user);
    }

    private Membership saveMembership(User user, EditorialOffice office, MembershipRole role) {
        Membership membership = dataManager.create(Membership.class);
        membership.setUser(user);
        membership.setOffice(office);
        membership.setRole(role);
        membership.setActive(true);
        return dataManager.save(membership);
    }

    private void grantEditorRoles(User user) {
        assignRole(user, MemberRole.CODE, RoleAssignmentRoleType.RESOURCE);
        assignRole(user, IsolationRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
        assignRole(user, OwnArticlesRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
        assignRole(user, EditorRole.CODE, RoleAssignmentRoleType.RESOURCE);
    }

    private void assignRole(User user, String roleCode, String roleType) {
        RoleAssignmentEntity assignment = dataManager.create(RoleAssignmentEntity.class);
        assignment.setUsername(user.getUsername());
        assignment.setRoleCode(roleCode);
        assignment.setRoleType(roleType);
        roleAssignments.add(dataManager.save(assignment));
    }
}