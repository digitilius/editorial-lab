// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.document.PastePlainTextConverter;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.security.EditorRole;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.security.OwnArticlesRole;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import com.digitilius.editoriallab.test_support.OpenApiResponseValidator;
import com.digitilius.editoriallab.test_support.PkceTestClient;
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
class ContractResponseValidationTest {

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

    User editorUser;
    User authorUser;
    EditorialOffice office;
    EditorialOffice otherOffice;

    @BeforeEach
    void setUp() {
        client = new PkceTestClient(port, objectMapper);

        office = createOffice("Contract office", "contract-office");
        otherOffice = createOffice("Contract other", "contract-other");

        editorUser = createEditorApiUser("editor");
        authorUser = createApiUser("author");

        memberships.add(createMembership(editorUser, office, MembershipRole.EDITOR, true));
        memberships.add(createMembership(editorUser, otherOffice, MembershipRole.EDITOR, true));
        memberships.add(createMembership(authorUser, office, MembershipRole.AUTHOR, true));

        editorUser.setDefaultOffice(office);
        editorUser = dataManager.save(editorUser);
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.prepareOfficeTeardown(dataManager, offices);
        users.forEach(user -> {
            User fresh = dataManager.load(User.class).id(user.getId()).optional().orElse(null);
            if (fresh != null) {
                fresh.setDefaultOffice(null);
                dataManager.save(fresh);
            }
        });
        articleIds.forEach(this::removeArticle);
        offices.forEach(this::removeOfficeArticles);
        offices.forEach(this::removeOfficeData);
        roleAssignments.forEach(this::removeIgnoringMembershipRule);
        memberships.forEach(this::removeIgnoringMembershipRule);
        users.forEach(this::removeIgnoringMembershipRule);
        offices.forEach(this::removeIgnoringMembershipRule);
    }

    @Test
    void implementedEndpointsMatchOpenApiSchemas() throws Exception {
        String editorToken = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        String authorToken = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);

        HttpResponse<String> meGet = client.get("/api/v1/me", editorToken);
        assertThat(meGet.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet("/me", meGet);

        String patchMeBody = "{\"defaultOffice\":\"" + otherOffice.getId() + "\"}";
        HttpResponse<String> mePatch = client.patchJson("/api/v1/me", editorToken, patchMeBody);
        assertThat(mePatch.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidPatch("/me", mePatch);

        UUID foreignOfficeId = UUID.randomUUID();
        HttpResponse<String> meForbidden = client.patchJson(
                "/api/v1/me", editorToken, "{\"defaultOffice\":\"" + foreignOfficeId + "\"}");
        assertThat(meForbidden.statusCode()).isEqualTo(403);
        OpenApiResponseValidator.assertValidPatch(
                "/me", meForbidden);

        String settingsPath = "/offices/" + office.getId() + "/settings";
        HttpResponse<String> settingsGet = client.get("/api/v1" + settingsPath, editorToken);
        assertThat(settingsGet.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(settingsPath, settingsGet);

        String settingsBody = "{\"enabledChecks\":[\"typography\",\"style\"]}";
        HttpResponse<String> settingsPut = client.putJson("/api/v1" + settingsPath, editorToken, settingsBody);
        assertThat(settingsPut.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidPut(settingsPath, settingsPut);

        String dictPath = "/offices/" + office.getId() + "/dictionaries";
        HttpResponse<String> dictList = client.get("/api/v1" + dictPath, editorToken);
        assertThat(dictList.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(dictPath, dictList);

        String dictBody = "{\"kind\":\"glossary\",\"name\":\"Contract glossary\"}";
        HttpResponse<String> dictCreate = client.postJson("/api/v1" + dictPath, editorToken, dictBody);
        assertThat(dictCreate.statusCode()).isEqualTo(201);
        OpenApiResponseValidator.assertValidPost(dictPath, dictCreate);
        UUID dictionaryId = UUID.fromString(objectMapper.readTree(dictCreate.body()).path("id").asString());

        String dictItemPath = dictPath + "/" + dictionaryId;
        String dictPatchBody = "{\"kind\":\"glossary\",\"name\":\"Renamed glossary\"}";
        HttpResponse<String> dictPatch = client.patchJson("/api/v1" + dictItemPath, editorToken, dictPatchBody);
        assertThat(dictPatch.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidPatch(dictItemPath, dictPatch);

        String entriesPath = dictItemPath + "/entries";
        HttpResponse<String> entriesList = client.get("/api/v1" + entriesPath, editorToken);
        assertThat(entriesList.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(entriesPath, entriesList);

        String entryBody = "{\"term\":\"term\",\"variants\":[\"v1\"]}";
        HttpResponse<String> entryCreate = client.postJson("/api/v1" + entriesPath, editorToken, entryBody);
        assertThat(entryCreate.statusCode()).isEqualTo(201);
        OpenApiResponseValidator.assertValidPost(entriesPath, entryCreate);
        UUID entryId = UUID.fromString(objectMapper.readTree(entryCreate.body()).path("id").asString());

        String entryItemPath = entriesPath + "/" + entryId;
        String entryPatchBody = "{\"term\":\"updated\"}";
        HttpResponse<String> entryPatch = client.patchJson("/api/v1" + entryItemPath, editorToken, entryPatchBody);
        assertThat(entryPatch.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidPatch(entryItemPath, entryPatch);

        String articlesPath = "/articles";
        HttpResponse<String> articlesList = client.get("/api/v1" + articlesPath, authorToken);
        assertThat(articlesList.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(articlesPath, articlesList);

        String createArticleBody = """
                {"office":"%s","title":"Contract article","source":"paste","text":"Line one"}
                """.formatted(office.getId());
        HttpResponse<String> articleCreate = client.postJson("/api/v1" + articlesPath, authorToken, createArticleBody);
        assertThat(articleCreate.statusCode()).isEqualTo(201);
        OpenApiResponseValidator.assertValidPost(articlesPath, articleCreate);
        UUID articleId = UUID.fromString(objectMapper.readTree(articleCreate.body()).path("id").asString());
        articleIds.add(articleId);

        String articlePath = articlesPath + "/" + articleId;
        HttpResponse<String> articleGet = client.get("/api/v1" + articlePath, authorToken);
        assertThat(articleGet.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(articlePath, articleGet);

        String sourcesPath = articlePath + "/sources";
        HttpResponse<String> sourcesList = client.get("/api/v1" + sourcesPath, authorToken);
        assertThat(sourcesList.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(sourcesPath, sourcesList);

        String articlePatchBody = "{\"title\":\"Contract article renamed\"}";
        HttpResponse<String> articlePatch = client.patchJson("/api/v1" + articlePath, authorToken, articlePatchBody);
        assertThat(articlePatch.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidPatch(articlePath, articlePatch);

        String draftPath = articlePath + "/draft";
        HttpResponse<String> draftGet = client.get("/api/v1" + draftPath, authorToken);
        assertThat(draftGet.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(draftPath, draftGet);

        int revision = objectMapper.readTree(draftGet.body()).path("revision").asInt();
        String doc = PastePlainTextConverter.fromPlainText(objectMapper, "Contract body");
        String draftPutBody = "{\"revision\":" + revision + ",\"doc\":" + doc + "}";
        HttpResponse<String> draftPut = client.putJson("/api/v1" + draftPath, authorToken, draftPutBody);
        assertThat(draftPut.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidPut(draftPath, draftPut);

        String versionsPath = articlePath + "/versions";
        HttpResponse<String> versionCommit = client.postJson("/api/v1" + versionsPath, authorToken, "{}");
        assertThat(versionCommit.statusCode()).isEqualTo(201);
        OpenApiResponseValidator.assertValidPost(versionsPath, versionCommit);
        UUID versionA = UUID.fromString(objectMapper.readTree(versionCommit.body()).path("id").asString());

        revision = objectMapper.readTree(
                client.get("/api/v1" + draftPath, authorToken).body()).path("revision").asInt();
        draftPutBody = "{\"revision\":" + revision + ",\"doc\":" + doc + "}";
        client.putJson("/api/v1" + draftPath, authorToken, draftPutBody);
        HttpResponse<String> versionCommitB = client.postJson("/api/v1" + versionsPath, authorToken, "{}");
        assertThat(versionCommitB.statusCode()).isEqualTo(201);
        UUID versionB = UUID.fromString(objectMapper.readTree(versionCommitB.body()).path("id").asString());

        HttpResponse<String> versionsList = client.get("/api/v1" + versionsPath, authorToken);
        assertThat(versionsList.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(versionsPath, versionsList);

        String versionPath = "/versions/" + versionB;
        HttpResponse<String> versionGet = client.get("/api/v1" + versionPath, authorToken);
        assertThat(versionGet.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(versionPath, versionGet);

        String diffPath = "/versions/" + versionA + "/diff/" + versionB;
        HttpResponse<String> diffGet = client.get("/api/v1" + diffPath, authorToken);
        assertThat(diffGet.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(diffPath, diffGet);

        HttpResponse<String> entryDelete = client.delete("/api/v1" + entryItemPath, editorToken);
        assertThat(entryDelete.statusCode()).isEqualTo(204);
        OpenApiResponseValidator.assertValidDelete(entryItemPath, entryDelete);

        HttpResponse<String> dictDelete = client.delete("/api/v1" + dictItemPath, editorToken);
        assertThat(dictDelete.statusCode()).isEqualTo(204);
        OpenApiResponseValidator.assertValidDelete(dictItemPath, dictDelete);


        // Error responses: status, content type and body must match the documented problem schema.
        String missingArticlePath = "/articles/" + UUID.randomUUID();
        HttpResponse<String> notFound = client.get("/api/v1" + missingArticlePath, authorToken);
        assertThat(notFound.statusCode()).isEqualTo(404);
        OpenApiResponseValidator.assertValidGet(missingArticlePath, notFound);

        HttpResponse<String> stale = client.putJson("/api/v1" + draftPath, authorToken,
                "{\"revision\":9999,\"doc\":" + doc + "}");
        assertThat(stale.statusCode()).isEqualTo(409);
        OpenApiResponseValidator.assertValidPut(draftPath, stale);

        String unknownDoc = "{\"type\":\"doc\",\"attrs\":{\"schemaVersion\":1},"
                + "\"content\":[{\"type\":\"mystery\"}]}";
        int currentRevision = objectMapper.readTree(
                client.get("/api/v1" + draftPath, authorToken).body()).path("revision").asInt();
        HttpResponse<String> unknownNode = client.putJson("/api/v1" + draftPath, authorToken,
                "{\"revision\":" + currentRevision + ",\"doc\":" + unknownDoc + "}");
        assertThat(unknownNode.statusCode()).isEqualTo(422);
        OpenApiResponseValidator.assertValidPut(draftPath, unknownNode);

        HttpResponse<String> badRequest = client.postJson("/api/v1" + articlesPath, authorToken, "{}");
        assertThat(badRequest.statusCode()).isEqualTo(400);
        OpenApiResponseValidator.assertValidPost(articlesPath, badRequest);

        HttpResponse<String> unauthenticated = client.get("/api/v1/me", null);
        assertThat(unauthenticated.statusCode()).isEqualTo(401);
        OpenApiResponseValidator.assertValidGet("/me", unauthenticated);

        String articleEventsPath = articlePath + "/events";
        HttpResponse<String> articleEvents = client.get("/api/v1" + articleEventsPath, authorToken);
        assertThat(articleEvents.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(articleEventsPath, articleEvents);

        String officeEventsPath = "/offices/" + office.getId() + "/events";
        HttpResponse<String> officeEvents = client.get("/api/v1" + officeEventsPath, editorToken);
        assertThat(officeEvents.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(officeEventsPath, officeEvents);

        HttpResponse<String> eventsBadRange = client.get(
                "/api/v1" + officeEventsPath + "?from=2030-02-01T00:00:00Z&to=2030-01-01T00:00:00Z",
                editorToken);
        assertThat(eventsBadRange.statusCode()).isEqualTo(400);
        OpenApiResponseValidator.assertValidGet(officeEventsPath, eventsBadRange);

        String usagePath = "/offices/" + office.getId() + "/usage";
        HttpResponse<String> notImplemented = client.get("/api/v1" + usagePath, editorToken);
        assertThat(notImplemented.statusCode()).isEqualTo(501);
        assertThat(client.readProblem(notImplemented).path("code").asString()).isEqualTo("NOT_IMPLEMENTED");
        OpenApiResponseValidator.assertValidGet(usagePath, notImplemented);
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
        EditorialOffice created = dataManager.create(EditorialOffice.class);
        created.setName(name);
        created.setSlug(slugSuffix + "-" + System.nanoTime());
        created = dataManager.save(created);
        offices.add(created);
        return created;
    }

    private Membership createMembership(User user, EditorialOffice officeEntity, MembershipRole role, boolean active) {
        Membership membership = dataManager.create(Membership.class);
        membership.setUser(user);
        membership.setOffice(officeEntity);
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

    private void removeOfficeData(EditorialOffice officeEntity) {
        dataManager.load(DictionaryEntry.class)
                .query("select e from editlab_DictionaryEntry e where e.office.id = :officeId")
                .parameter("officeId", officeEntity.getId())
                .list()
                .forEach(this::removeIgnoringMembershipRule);
        dataManager.load(Dictionary.class)
                .query("select d from editlab_Dictionary d where d.office.id = :officeId")
                .parameter("officeId", officeEntity.getId())
                .list()
                .forEach(this::removeIgnoringMembershipRule);
        dataManager.load(OfficeSettings.class)
                .query("select s from editlab_OfficeSettings s where s.office.id = :officeId")
                .parameter("officeId", officeEntity.getId())
                .list()
                .forEach(this::removeIgnoringMembershipRule);
    }

    private void removeOfficeArticles(EditorialOffice officeEntity) {
        dataManager.load(Article.class)
                .query("select a from editlab_Article a where a.office.id = :officeId")
                .parameter("officeId", officeEntity.getId())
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