// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.document.PastePlainTextConverter;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.CheckRun;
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
import com.digitilius.editoriallab.test_support.OpenApiResponseValidator;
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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
class ChecksApiIntegrationTest {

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
    User otherOfficeAuthor;

    @BeforeEach
    void setUp() {
        client = new PkceTestClient(port, objectMapper);

        memberOffice = createOffice("Checks office", "checks-office");
        otherOffice = createOffice("Checks other office", "checks-other");

        authorA = createApiUser("checks-author-a");
        authorB = createApiUser("checks-author-b");
        editorUser = createEditorApiUser("checks-editor");
        otherOfficeAuthor = createApiUser("checks-other-author");

        memberships.add(createMembership(authorA, memberOffice, MembershipRole.AUTHOR, true));
        memberships.add(createMembership(authorB, memberOffice, MembershipRole.AUTHOR, true));
        memberships.add(createMembership(editorUser, memberOffice, MembershipRole.EDITOR, true));
        memberships.add(createMembership(otherOfficeAuthor, otherOffice, MembershipRole.AUTHOR, true));
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.prepareOfficeTeardown(dataManager, offices);
        articleIds.forEach(this::removeArticle);
        offices.forEach(this::removeOfficeArtifacts);
        roleAssignments.forEach(this::removeIgnoringMembershipRule);
        memberships.forEach(this::removeIgnoringMembershipRule);
        users.forEach(this::removeIgnoringMembershipRule);
        offices.forEach(this::removeIgnoringMembershipRule);
    }

    @Test
    void enqueuePassportAndSingleRun() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Runs happy path");
        commitDraft(token, articleId, "Checked text");

        String runsPath = "/articles/" + articleId + "/runs";
        HttpResponse<String> postResponse = client.postJson(
                "/api/v1" + runsPath,
                token,
                "{\"types\":[\"typography\"]}");
        assertThat(postResponse.statusCode()).isEqualTo(202);
        OpenApiResponseValidator.assertValidPost(runsPath, postResponse);

        JsonNode created = objectMapper.readTree(postResponse.body());
        assertThat(created.isArray()).isTrue();
        assertThat(created).hasSize(1);
        JsonNode runNode = created.get(0);
        UUID runId = UUID.fromString(runNode.path("id").asString());
        assertThat(runNode.path("checkType").asString()).isEqualTo("typography");
        String status = runNode.path("status").asString();
        assertThat(status).isIn("queued", "done");

        HttpResponse<String> passportResponse = client.get("/api/v1" + runsPath, token);
        assertThat(passportResponse.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(runsPath, passportResponse);
        assertThat(objectMapper.readTree(passportResponse.body()).toString()).contains(runId.toString());

        String runPath = "/runs/" + runId;
        HttpResponse<String> runResponse = client.get("/api/v1" + runPath, token);
        assertThat(runResponse.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(runPath, runResponse);
        assertThat(objectMapper.readTree(runResponse.body()).path("id").asString()).isEqualTo(runId.toString());
    }

    @Test
    void passportEmptyBeforeRuns() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "No runs yet");
        commitDraft(token, articleId, "Text");

        String runsPath = "/articles/" + articleId + "/runs";
        HttpResponse<String> response = client.get("/api/v1" + runsPath, token);
        assertThat(response.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(runsPath, response);
        assertThat(objectMapper.readTree(response.body())).isEmpty();
    }

    @Test
    void draftDirtyReturns409() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Dirty draft runs");
        commitDraft(token, articleId, "Committed");

        String doc = PastePlainTextConverter.fromPlainText(objectMapper, "Uncommitted edit");
        int revision = objectMapper.readTree(
                client.get("/api/v1/articles/" + articleId + "/draft", token).body())
                .path("revision").asInt();
        client.putJson("/api/v1/articles/" + articleId + "/draft", token,
                "{\"revision\":" + revision + ",\"doc\":" + doc + "}");

        String runsPath = "/articles/" + articleId + "/runs";
        HttpResponse<String> response = client.postJson(
                "/api/v1" + runsPath, token, "{\"types\":[\"typography\"]}");
        assertThat(response.statusCode()).isEqualTo(409);
        OpenApiResponseValidator.assertValidPost(runsPath, response);
        assertThat(client.readProblem(response).path("code").asString()).isEqualTo("DRAFT_DIRTY");
    }

    @Test
    void noCommittedVersionReturns409() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "No version runs");

        String runsPath = "/articles/" + articleId + "/runs";
        HttpResponse<String> response = client.postJson(
                "/api/v1" + runsPath, token, "{\"types\":[\"typography\"]}");
        assertThat(response.statusCode()).isEqualTo(409);
        OpenApiResponseValidator.assertValidPost(runsPath, response);
        assertThat(client.readProblem(response).path("code").asString()).isEqualTo("CONFLICT");
    }

    @Test
    void emptyTypesReturns400() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Empty types");
        commitDraft(token, articleId, "Text");

        String runsPath = "/articles/" + articleId + "/runs";
        HttpResponse<String> response = client.postJson(
                "/api/v1" + runsPath, token, "{\"types\":[]}");
        assertThat(response.statusCode()).isEqualTo(400);
        OpenApiResponseValidator.assertValidPost(runsPath, response);
    }

    @Test
    void unknownArticleReturns404() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = UUID.randomUUID();
        String runsPath = "/articles/" + articleId + "/runs";

        HttpResponse<String> post = client.postJson(
                "/api/v1" + runsPath, token, "{\"types\":[\"typography\"]}");
        assertThat(post.statusCode()).isEqualTo(404);

        HttpResponse<String> get = client.get("/api/v1" + runsPath, token);
        assertThat(get.statusCode()).isEqualTo(404);
    }

    @Test
    void unknownRunReturns404() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        String runPath = "/runs/" + UUID.randomUUID();
        HttpResponse<String> response = client.get("/api/v1" + runPath, token);
        assertThat(response.statusCode()).isEqualTo(404);
    }

    @Test
    void unauthenticatedReturns401() throws Exception {
        HttpResponse<String> response = client.get("/api/v1/runs/" + UUID.randomUUID(), null);
        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(client.readProblem(response).path("code").asString()).isEqualTo("UNAUTHENTICATED");
    }

    @Test
    void authorCannotSeePeerArticleRuns() throws Exception {
        String tokenA = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        String tokenB = client.obtainAccessToken(authorB.getUsername(), PASSWORD);

        UUID articleId = createArticleViaApi(tokenA, "Author A only");
        commitDraft(tokenA, articleId, "Private");
        String runsPath = "/articles/" + articleId + "/runs";

        HttpResponse<String> passport = client.get("/api/v1" + runsPath, tokenB);
        assertThat(passport.statusCode()).isEqualTo(404);

        HttpResponse<String> post = client.postJson(
                "/api/v1" + runsPath, tokenB, "{\"types\":[\"typography\"]}");
        assertThat(post.statusCode()).isEqualTo(404);
    }

    @Test
    void crossOfficeRunIdReturns404() throws Exception {
        String otherToken = client.obtainAccessToken(otherOfficeAuthor.getUsername(), PASSWORD);
        UUID otherArticleId = createArticleInOffice(otherToken, otherOffice, "Other office article");
        commitDraft(otherToken, otherArticleId, "Other text");

        String runsPath = "/articles/" + otherArticleId + "/runs";
        HttpResponse<String> post = client.postJson(
                "/api/v1" + runsPath, otherToken, "{\"types\":[\"facts\"]}");
        assertThat(post.statusCode()).isEqualTo(202);
        UUID runId = UUID.fromString(objectMapper.readTree(post.body()).get(0).path("id").asString());

        String editorToken = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        HttpResponse<String> get = client.get("/api/v1/runs/" + runId, editorToken);
        assertThat(get.statusCode()).isEqualTo(404);
    }

    private void commitDraft(String token, UUID articleId, String plainText) throws Exception {
        String doc = PastePlainTextConverter.fromPlainText(objectMapper, plainText);
        int revision = objectMapper.readTree(
                client.get("/api/v1/articles/" + articleId + "/draft", token).body())
                .path("revision").asInt();
        client.putJson("/api/v1/articles/" + articleId + "/draft", token,
                "{\"revision\":" + revision + ",\"doc\":" + doc + "}");
        HttpResponse<String> commit =
                client.postJson("/api/v1/articles/" + articleId + "/versions", token, "{}");
        assertThat(commit.statusCode()).isEqualTo(201);
    }

    private UUID createArticleViaApi(String token, String title) throws Exception {
        return createArticleInOffice(token, memberOffice, title);
    }

    private UUID createArticleInOffice(String token, EditorialOffice office, String title) throws Exception {
        String body = """
                {"office":"%s","title":%s,"source":"paste","text":"body"}
                """.formatted(office.getId(), objectMapper.writeValueAsString(title));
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
        dataManager.load(CheckRun.class)
                .query("select r from editlab_CheckRun r where r.article.id = :articleId")
                .parameter("articleId", articleId)
                .list()
                .forEach(this::removeIgnoringMembershipRule);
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

    private void removeOfficeArtifacts(EditorialOffice office) {
        dataManager.load(CheckRun.class)
                .query("select r from editlab_CheckRun r where r.office.id = :officeId")
                .parameter("officeId", office.getId())
                .list()
                .forEach(this::removeIgnoringMembershipRule);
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