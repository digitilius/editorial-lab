// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.test_support;

import com.digitilius.editoriallab.events.AccessTokenSupport;
import com.digitilius.editoriallab.events.EditorialSseHostSpi;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.security.EditorRole;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.security.OwnArticlesRole;
import com.digitilius.jmixsse.SseConnectionRegistry;
import com.digitilius.jmixsse.SseEvent;
import com.digitilius.jmixsse.SseSubscriber;
import com.digitilius.jmixsse.SseEventPublisher;
import com.digitilius.jmixsse.SseEventRequest;
import com.digitilius.jmixsse.SseJournal;
import io.jmix.core.DataManager;
import io.jmix.core.security.SystemAuthenticator;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Shared fixtures for HTTP SSE end-to-end tests ({@code GET /api/v1/events}).
 */
public abstract class SseStreamE2eSupport {

    protected static final String PASSWORD = "secret";
    protected static final String EVENTS_PATH = "/api/v1/events";

    @Autowired
    protected DataManager dataManager;

    @Autowired
    protected SseJournal sseJournal;

    @Autowired
    protected SseEventPublisher sseEventPublisher;

    @Autowired
    protected SystemAuthenticator systemAuthenticator;

    @Autowired
    protected SseConnectionRegistry sseConnectionRegistry;

    @Autowired
    protected EditorialSseHostSpi editorialSseHostSpi;

    @Autowired
    protected AccessTokenSupport accessTokenSupport;

    @Autowired
    protected ObjectMapper objectMapper;

    @Value("${local.server.port}")
    protected int port;

    protected PkceTestClient client;

    protected final List<UUID> articleIds = new ArrayList<>();
    protected final List<Membership> memberships = new ArrayList<>();
    protected final List<RoleAssignmentEntity> roleAssignments = new ArrayList<>();
    protected final List<User> users = new ArrayList<>();
    protected final List<EditorialOffice> offices = new ArrayList<>();

    protected EditorialOffice office;
    protected EditorialOffice otherOffice;
    protected User editor;
    protected User author;
    protected User otherAuthor;
    protected User outsider;
    protected UUID articleId;

    protected void prepareFixture() throws Exception {
        client = new PkceTestClient(port, objectMapper);
        // HSQLDB may assign JSSE_EVENT.ID=0 first; jmix-sse delivers live events only when id > replay cursor (0).
        systemAuthenticator.withSystem(() -> {
            sseEventPublisher.publish(
                    SseEventRequest.builder("sse-e2e-journal-warmup").payload(Map.of("warmup", true)).build());
            return null;
        });
        office = createOffice("SSE e2e", "sse-e2e");
        otherOffice = createOffice("SSE e2e other", "sse-e2e-other");
        editor = createApiUser("sse-e2e-editor");
        author = createApiUser("sse-e2e-author");
        otherAuthor = createApiUser("sse-e2e-other-author");
        outsider = createApiUser("sse-e2e-outsider");
        assignRole(editor.getUsername(), EditorRole.CODE, RoleAssignmentRoleType.RESOURCE);
        memberships.add(createMembership(editor, office, MembershipRole.EDITOR));
        memberships.add(createMembership(author, office, MembershipRole.AUTHOR));
        memberships.add(createMembership(otherAuthor, office, MembershipRole.AUTHOR));
        memberships.add(createMembership(outsider, otherOffice, MembershipRole.AUTHOR));
        String authorToken = client.obtainAccessToken(author.getUsername(), PASSWORD);
        articleId = createArticleViaApi(authorToken, "SSE e2e article");
    }

    protected void disposeFixture() {
        TestEventCleanup.prepareOfficeTeardown(dataManager, offices);
        articleIds.forEach(this::removeArticle);
        roleAssignments.forEach(entity -> removeIgnoringMembershipRule(entity));
        memberships.forEach(entity -> removeIgnoringMembershipRule(entity));
        users.forEach(this::removeIgnoringMembershipRule);
        offices.forEach(this::removeIgnoringMembershipRule);
    }

    protected SseTestClient openStream(User user, String lastEventId) throws Exception {
        String token = client.obtainAccessToken(user.getUsername(), PASSWORD);
        Instant tokenExpiry = accessTokenSupport.findAccessTokenExpiresAt(token).orElse(null);
        assertThat(tokenExpiry).as("reference access token expiry (sets SSE servlet timeout)").isNotNull();
        assertThat(tokenExpiry).isAfter(Instant.now());
        SseTestClient stream = SseTestClient.connect(port, EVENTS_PATH, token, lastEventId);
        assertThat(stream.status()).as("GET %s status", EVENTS_PATH).isEqualTo(200);
        assertThat(stream.nextComment("connected", 10_000)).isNotNull();
        assertThat(sseConnectionRegistry.connectionCount(user.getId().toString())).isEqualTo(1);
        return stream;
    }

    protected SseTestClient.Frame patchArticleAndExpectChanged(
            User asAuthor, User subscriberUser, SseTestClient subscriber, String title) throws Exception {
        int journalBefore = sseJournal.findAfter(-1, 10_000).size();
        patchArticleOnly(asAuthor, title);
        assertThat(sseJournal.findAfter(-1, 10_000)).hasSizeGreaterThan(journalBefore);
        SseEvent latest = sseJournal.findAfter(-1, 10_000).getLast();
        assertThat(latest.id()).as("live SSE delivery requires journal id > replay cursor 0 on HSQLDB").isPositive();
        assertThat(editorialSseHostSpi.isVisible(
                latest, new SseSubscriber(subscriberUser.getId().toString(), null, null, null))).isTrue();
        SseTestClient.Frame frame = awaitArticleChanged(subscriber, 10_000);
        assertArticleChangedFrame(frame);
        return frame;
    }

    protected void patchArticleOnly(User asAuthor, String title) throws Exception {
        String token = client.obtainAccessToken(asAuthor.getUsername(), PASSWORD);
        HttpResponse<String> response = client.patchJson(
                "/api/v1/articles/" + articleId,
                token,
                "{\"title\":" + objectMapper.writeValueAsString(title) + "}");
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(response.body()).path("title").asString()).isEqualTo(title);
    }

    protected void assertArticleChangedFrame(SseTestClient.Frame frame) throws Exception {
        assertThat(frame.event()).isEqualTo("article.changed");
        assertThat(frame.id()).isNotBlank();
        assertThat(frame.data()).isNotBlank();
        OpenApiResponseValidator.assertValidSseEvent(frame.data());
        JsonNode data = objectMapper.readTree(frame.data());
        assertThat(data.path("type").asString()).isEqualTo("article.changed");
        assertThat(UUID.fromString(data.path("articleId").asString())).isEqualTo(articleId);
        assertThat(UUID.fromString(data.path("officeId").asString())).isEqualTo(office.getId());
    }

    protected static long eventIdAsLong(String id) {
        return Long.parseLong(id.trim());
    }

    protected static SseTestClient.Frame awaitArticleChanged(SseTestClient subscriber, long timeoutMillis)
            throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        List<String> seen = new ArrayList<>();
        while (System.currentTimeMillis() < deadline) {
            SseTestClient.Frame frame = subscriber.nextFrame(
                    Math.max(deadline - System.currentTimeMillis(), 1));
            if (frame == null) {
                break;
            }
            seen.add(describeFrame(frame));
            if ("article.changed".equals(frame.event())) {
                return frame;
            }
        }
        throw new AssertionError(
                "Timed out after %d ms waiting for article.changed; frames: %s".formatted(timeoutMillis, seen));
    }

    private static String describeFrame(SseTestClient.Frame frame) {
        if (frame.comment() != null) {
            return "comment:" + frame.comment();
        }
        return "event:" + frame.event() + " id:" + frame.id();
    }

    private UUID createArticleViaApi(String token, String title) throws Exception {
        String body = """
                {"office":"%s","title":%s,"source":"paste","text":"body"}
                """.formatted(office.getId(), objectMapper.writeValueAsString(title));
        HttpResponse<String> response = client.postJson("/api/v1/articles", token, body);
        assertThat(response.statusCode()).isEqualTo(201);
        UUID id = UUID.fromString(objectMapper.readTree(response.body()).path("id").asString());
        articleIds.add(id);
        return id;
    }

    private EditorialOffice createOffice(String name, String slugSuffix) {
        EditorialOffice entity = dataManager.create(EditorialOffice.class);
        entity.setName(name);
        entity.setSlug(slugSuffix + "-" + System.nanoTime());
        entity = dataManager.save(entity);
        offices.add(entity);
        return entity;
    }

    private User createApiUser(String prefix) {
        User user = dataManager.create(User.class);
        user.setUsername(prefix + "-" + System.nanoTime());
        user.setPassword("{noop}" + PASSWORD);
        user = dataManager.save(user);
        users.add(user);
        assignRole(user.getUsername(), MemberRole.CODE, RoleAssignmentRoleType.RESOURCE);
        assignRole(user.getUsername(), IsolationRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
        assignRole(user.getUsername(), OwnArticlesRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
        return user;
    }

    private Membership createMembership(User user, EditorialOffice savedOffice, MembershipRole role) {
        Membership membership = dataManager.create(Membership.class);
        membership.setUser(user);
        membership.setOffice(savedOffice);
        membership.setRole(role);
        membership.setActive(true);
        return dataManager.save(membership);
    }

    private void assignRole(String username, String roleCode, String roleType) {
        RoleAssignmentEntity assignment = dataManager.create(RoleAssignmentEntity.class);
        assignment.setUsername(username);
        assignment.setRoleCode(roleCode);
        assignment.setRoleType(roleType);
        roleAssignments.add(dataManager.save(assignment));
    }

    private void removeArticle(UUID id) {
        dataManager.load(com.digitilius.editoriallab.entity.Article.class).id(id).optional().ifPresent(article -> {
            article.setCurrentVersion(null);
            dataManager.save(article);
        });
        dataManager.load(com.digitilius.editoriallab.entity.TextVersion.class)
                .query("select v from editlab_TextVersion v where v.article.id = :articleId")
                .parameter("articleId", id)
                .list()
                .forEach(this::removeIgnoringMembershipRule);
        dataManager.load(com.digitilius.editoriallab.entity.Article.class).id(id).optional()
                .ifPresent(this::removeIgnoringMembershipRule);
    }

    private void removeIgnoringMembershipRule(Object entity) {
        if (entity instanceof EditorialOffice loadedOffice) {
            dataManager.load(EditorialOffice.class)
                    .id(loadedOffice.getId())
                    .optional()
                    .ifPresent(loaded -> dataManager.save(new SaveContext()
                            .removing(loaded)
                            .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
            return;
        }
        try {
            dataManager.save(new SaveContext()
                    .removing(entity)
                    .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
        } catch (RuntimeException ignored) {
            // Entity may already be gone.
        }
    }
}