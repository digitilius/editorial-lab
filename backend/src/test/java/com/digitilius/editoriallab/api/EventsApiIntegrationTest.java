// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.document.PastePlainTextConverter;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.security.EditorRole;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.security.OwnArticlesRole;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.PkceTestClient;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.http.HttpResponse;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
class EventsApiIntegrationTest {

    private static final String PASSWORD = "secret";

    @Autowired
    DataManager dataManager;

    @Autowired
    ObjectMapper objectMapper;

    @Value("${local.server.port}")
    int port;

    PkceTestClient client;

    final List<RoleAssignmentEntity> roleAssignments = new ArrayList<>();
    final List<Membership> memberships = new ArrayList<>();
    final List<User> users = new ArrayList<>();
    final List<EditorialOffice> offices = new ArrayList<>();
    final List<UUID> articleIds = new ArrayList<>();

    EditorialOffice memberOffice;
    EditorialOffice otherOffice;
    User authorA;
    User authorB;
    User editorUser;
    User outsiderUser;
    Membership authorAMembership;
    Membership editorMembership;

    @BeforeEach
    void setUp() {
        client = new PkceTestClient(port, objectMapper);

        memberOffice = createOffice("Events office", "events-office");
        otherOffice = createOffice("Events other office", "events-other");

        authorA = createApiUser("author-a");
        authorB = createApiUser("author-b");
        editorUser = createEditorApiUser("editor");
        outsiderUser = createApiUser("outsider");

        authorAMembership = createMembership(authorA, memberOffice, MembershipRole.AUTHOR, true);
        memberships.add(authorAMembership);
        memberships.add(createMembership(authorB, memberOffice, MembershipRole.AUTHOR, true));
        editorMembership = createMembership(editorUser, memberOffice, MembershipRole.EDITOR, true);
        memberships.add(editorMembership);
        memberships.add(createMembership(outsiderUser, otherOffice, MembershipRole.AUTHOR, true));
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.prepareOfficeTeardown(dataManager, offices);
        articleIds.forEach(this::removeArticle);
        offices.forEach(this::removeOfficeArticles);
        roleAssignments.forEach(this::removeIgnoringMembershipRule);
        memberships.forEach(this::removeIgnoringMembershipRule);
        users.forEach(this::removeIgnoringMembershipRule);
        offices.forEach(this::removeIgnoringMembershipRule);
    }

    @Test
    void articleEventsAfterCreatePatchAndCommit() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);

        UUID articleId = createArticleViaApi(token, "Event trail article");
        client.patchJson(
                "/api/v1/articles/" + articleId,
                token,
                "{\"title\":\"Event trail renamed\"}");

        String doc = PastePlainTextConverter.fromPlainText(objectMapper, "Committed text");
        int revision = objectMapper.readTree(
                client.get("/api/v1/articles/" + articleId + "/draft", token).body())
                .path("revision").asInt();
        client.putJson("/api/v1/articles/" + articleId + "/draft", token,
                "{\"revision\":" + revision + ",\"doc\":" + doc + "}");
        client.postJson("/api/v1/articles/" + articleId + "/versions", token, "{}");

        HttpResponse<String> eventsResponse =
                client.get("/api/v1/articles/" + articleId + "/events", token);
        assertThat(eventsResponse.statusCode()).isEqualTo(200);
        JsonNode page = objectMapper.readTree(eventsResponse.body());
        assertThat(page.path("total").asInt()).isEqualTo(4);

        List<String> types = new ArrayList<>();
        page.path("items").forEach(item -> types.add(item.path("type").asString()));
        assertThat(types.subList(0, 2)).containsExactlyInAnyOrder("version.committed", "article.changed");
        assertThat(types.get(2)).isEqualTo("article.changed");
        assertThat(types.get(3)).isEqualTo("article.created");

        JsonNode newest = page.path("items").get(0);
        assertThat(newest.path("article").path("id").asString()).isEqualTo(articleId.toString());
        assertThat(newest.path("actor").path("membershipId").asString())
                .isEqualTo(authorAMembership.getId().toString());
    }

    @Test
    void officeEventsFiltersPaginationAndVisibility() throws Exception {
        String authorAToken = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        String authorBToken = client.obtainAccessToken(authorB.getUsername(), PASSWORD);
        String editorToken = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        String outsiderToken = client.obtainAccessToken(outsiderUser.getUsername(), PASSWORD);

        UUID articleA = createArticleViaApi(authorAToken, "Article A events");
        UUID articleB = createArticleViaApi(authorBToken, "Article B events");

        String settingsPath = "/api/v1/offices/" + memberOffice.getId() + "/settings";
        client.putJson(settingsPath, editorToken, "{\"enabledChecks\":[\"typography\"]}");

        OffsetDateTime beforeSettings = OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(1);
        client.putJson(settingsPath, editorToken, "{\"enabledChecks\":[\"typography\",\"style\"]}");
        OffsetDateTime afterSettings = OffsetDateTime.now(ZoneOffset.UTC).plusSeconds(1);

        String officeEventsPath = "/api/v1/offices/" + memberOffice.getId() + "/events";

        HttpResponse<String> forbidden =
                client.get(officeEventsPath, outsiderToken);
        assertThat(forbidden.statusCode()).isEqualTo(403);
        assertThat(client.readProblem(forbidden).path("code").asString()).isEqualTo("NO_MEMBERSHIP");

        HttpResponse<String> noToken = client.get(officeEventsPath, null);
        assertThat(noToken.statusCode()).isEqualTo(401);

        HttpResponse<String> unknownArticleEvents =
                client.get("/api/v1/articles/" + UUID.randomUUID() + "/events", authorAToken);
        assertThat(unknownArticleEvents.statusCode()).isEqualTo(404);

        HttpResponse<String> badRange = client.get(
                officeEventsPath + "?from=2030-01-02T00:00:00Z&to=2030-01-01T00:00:00Z",
                editorToken);
        assertThat(badRange.statusCode()).isEqualTo(400);
        assertThat(client.readProblem(badRange).path("code").asString()).isEqualTo("VALIDATION");

        HttpResponse<String> paged = client.get(officeEventsPath + "?page=0&size=1", editorToken);
        assertThat(paged.statusCode()).isEqualTo(200);
        JsonNode pagedBody = objectMapper.readTree(paged.body());
        assertThat(pagedBody.path("size").asInt()).isEqualTo(1);
        assertThat(pagedBody.path("page").asInt()).isZero();
        assertThat(pagedBody.path("items")).hasSize(1);
        assertThat(pagedBody.path("total").asInt()).isGreaterThanOrEqualTo(4);

        HttpResponse<String> byType = client.get(
                officeEventsPath + "?type=article.created", editorToken);
        assertThat(byType.statusCode()).isEqualTo(200);
        JsonNode typeBody = objectMapper.readTree(byType.body());
        assertThat(typeBody.path("items")).isNotEmpty();
        typeBody.path("items").forEach(item ->
                assertThat(item.path("type").asString()).isEqualTo("article.created"));

        HttpResponse<String> byActor = client.get(
                officeEventsPath + "?actor=" + authorAMembership.getId(), editorToken);
        assertThat(byActor.statusCode()).isEqualTo(200);
        JsonNode actorBody = objectMapper.readTree(byActor.body());
        assertThat(actorBody.path("items")).isNotEmpty();
        actorBody.path("items").forEach(item ->
                assertThat(item.path("actor").path("membershipId").asString())
                        .isEqualTo(authorAMembership.getId().toString()));

        HttpResponse<String> byArticle = client.get(
                officeEventsPath + "?article=" + articleB, editorToken);
        assertThat(byArticle.statusCode()).isEqualTo(200);
        JsonNode articleBody = objectMapper.readTree(byArticle.body());
        assertThat(articleBody.path("total").asInt()).isGreaterThanOrEqualTo(1);
        articleBody.path("items").forEach(item ->
                assertThat(item.path("article").path("id").asString()).isEqualTo(articleB.toString()));

        HttpResponse<String> combined = client.get(
                officeEventsPath
                        + "?from=" + beforeSettings
                        + "&to=" + afterSettings
                        + "&type=settings.changed"
                        + "&actor=" + editorMembership.getId(),
                editorToken);
        assertThat(combined.statusCode()).isEqualTo(200);
        JsonNode combinedBody = objectMapper.readTree(combined.body());
        combinedBody.path("items").forEach(item ->
                assertThat(item.path("type").asString()).isEqualTo("settings.changed"));
        // The window holds the second settings change and possibly the first one (one-second margin).
        assertThat(combinedBody.path("items").size()).isBetween(1, 2);
        assertThat(combinedBody.path("total").asInt()).isEqualTo(combinedBody.path("items").size());

        HttpResponse<String> authorFeed = client.get(officeEventsPath, authorAToken);
        assertThat(authorFeed.statusCode()).isEqualTo(200);
        JsonNode authorBody = objectMapper.readTree(authorFeed.body());
        JsonNode authorItems = authorBody.path("items");
        // The total is counted under the same row-level policies as the items.
        assertThat(authorBody.path("total").asInt()).isEqualTo(authorItems.size());
        List<String> authorArticleIds = new ArrayList<>();
        authorItems.forEach(item -> {
            if (item.path("article").isObject()) {
                authorArticleIds.add(item.path("article").path("id").asString());
            }
        });
        assertThat(authorArticleIds).contains(articleA.toString());
        assertThat(authorArticleIds).doesNotContain(articleB.toString());
        assertThat(authorItems.size()).isGreaterThanOrEqualTo(1);
        boolean hasOfficeLevel = false;
        for (JsonNode item : authorItems) {
            if (item.path("type").asString().equals("settings.changed")) {
                hasOfficeLevel = true;
                break;
            }
        }
        assertThat(hasOfficeLevel).isTrue();

        HttpResponse<String> editorFeed = client.get(officeEventsPath + "?article=" + articleB, editorToken);
        assertThat(editorFeed.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(editorFeed.body()).path("total").asInt()).isGreaterThanOrEqualTo(1);

        HttpResponse<String> editorAll = client.get(officeEventsPath, editorToken);
        assertThat(editorAll.statusCode()).isEqualTo(200);
        List<String> editorArticleIds = new ArrayList<>();
        objectMapper.readTree(editorAll.body()).path("items").forEach(item -> {
            if (item.path("article").isObject()) {
                editorArticleIds.add(item.path("article").path("id").asString());
            }
        });
        assertThat(editorArticleIds).contains(articleA.toString(), articleB.toString());
    }

    private UUID createArticleViaApi(String token, String title) throws Exception {
        String body = """
                {"office":"%s","title":%s,"source":"paste","text":"body"}
                """.formatted(memberOffice.getId(), objectMapper.writeValueAsString(title));
        HttpResponse<String> response = client.postJson("/api/v1/articles", token, body);
        assertThat(response.statusCode()).isEqualTo(201);
        UUID id = UUID.fromString(objectMapper.readTree(response.body()).path("id").asString());
        articleIds.add(id);
        return id;
    }

    private User createEditorApiUser(String prefix) {
        User user = createApiUser(prefix);
        assignRole(user.getUsername(), EditorRole.CODE, RoleAssignmentRoleType.RESOURCE);
        return user;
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

    private void assignRole(String username, String roleCode, String roleType) {
        RoleAssignmentEntity assignment = dataManager.create(RoleAssignmentEntity.class);
        assignment.setUsername(username);
        assignment.setRoleCode(roleCode);
        assignment.setRoleType(roleType);
        roleAssignments.add(dataManager.save(assignment));
    }

    private EditorialOffice createOffice(String name, String slugSuffix) {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName(name);
        office.setSlug(slugSuffix + "-" + System.nanoTime());
        office = dataManager.save(office);
        offices.add(office);
        return office;
    }

    private Membership createMembership(User user, EditorialOffice office, MembershipRole role, boolean active) {
        Membership membership = dataManager.create(Membership.class);
        membership.setUser(user);
        membership.setOffice(office);
        membership.setRole(role);
        membership.setActive(active);
        return dataManager.save(membership);
    }

    private void removeArticle(UUID articleId) {
        dataManager.load(Article.class).id(articleId).optional().ifPresent(article -> {
            article.setCurrentVersion(null);
            dataManager.save(article);
        });
        dataManager.load(TextVersion.class)
                .query("select v from editlab_TextVersion v where v.article.id = :articleId")
                .parameter("articleId", articleId)
                .list()
                .forEach(this::removeIgnoringMembershipRule);
        dataManager.load(Article.class).id(articleId).optional()
                .ifPresent(this::removeIgnoringMembershipRule);
    }

    private void removeOfficeArticles(EditorialOffice office) {
        dataManager.load(Article.class)
                .query("select a from editlab_Article a where a.office.id = :officeId")
                .parameter("officeId", office.getId())
                .list()
                .forEach(article -> {
                    articleIds.add(article.getId());
                    removeArticle(article.getId());
                });
    }

    private void removeIgnoringMembershipRule(Object entity) {
        if (entity instanceof EditorialOffice) {
            dataManager.load(EditorialOffice.class)
                    .id(((EditorialOffice) entity).getId())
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