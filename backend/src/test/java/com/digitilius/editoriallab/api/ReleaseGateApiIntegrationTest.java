// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticlePublication;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingStatus;
import com.digitilius.editoriallab.entity.FindingType;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.TranslationMode;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.security.EditorRole;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.security.OwnArticlesRole;
import com.digitilius.editoriallab.entity.VersionReason;
import com.digitilius.editoriallab.service.ArticleService;
import com.digitilius.editoriallab.service.VersionService;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.PkceTestClient;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.security.SystemAuthenticator;
import io.jmix.data.PersistenceHints;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
import java.net.http.HttpResponse;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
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

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
class ReleaseGateApiIntegrationTest {

    private static final String PASSWORD = "secret";

    @Autowired
    DataManager dataManager;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    VersionService versionService;

    @Autowired
    ArticleService articleService;

    @Autowired
    SystemAuthenticator systemAuthenticator;

    @Value("${local.server.port}")
    int port;

    PkceTestClient client;
    final List<RoleAssignmentEntity> roleAssignments = new ArrayList<>();
    final List<Membership> memberships = new ArrayList<>();
    final List<User> users = new ArrayList<>();
    final List<EditorialOffice> offices = new ArrayList<>();
    final List<UUID> articleIds = new ArrayList<>();

    User editorUser;
    EditorialOffice office;
    Membership editorMembership;

    @BeforeEach
    void setUp() {
        client = new PkceTestClient(port, objectMapper);
        office = createOffice("Release gate", "rg-api");
        editorUser = createEditorUser("rg-editor");
        editorMembership = createMembership(editorUser, office, MembershipRole.EDITOR);
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.prepareOfficeTeardown(dataManager, offices);
        articleIds.forEach(this::removeArticle);
        offices.forEach(o -> dataManager.load(Article.class)
                .query("select a from editlab_Article a where a.office.id = :id")
                .parameter("id", o.getId())
                .list()
                .forEach(a -> removeArticle(a.getId())));
        roleAssignments.forEach(this::removeIgnoringMembershipRule);
        memberships.forEach(this::removeIgnoringMembershipRule);
        users.forEach(this::removeIgnoringMembershipRule);
        offices.forEach(this::removeIgnoringMembershipRule);
    }

    @Test
    void checklistAndPreview() throws Exception {
        Article article = seedArticleWithVersion();
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        String putBody = """
                {"articleId":"%s","attribution":"A","editorNote":"N","categories":["1","2","3"],
                "tags":["a","b"],"aiDisclosure":true,"originalPublishedAt":"2019-01-01T00:00:00Z"}
                """.formatted(article.getId());
        assertThat(client.putJson("/api/v1/articles/" + article.getId() + "/publication", token, putBody)
                .statusCode()).isEqualTo(200);

        HttpResponse<String> gateResponse =
                client.get("/api/v1/articles/" + article.getId() + "/release-gate", token);
        assertThat(gateResponse.statusCode()).isEqualTo(200);
        JsonNode gate = objectMapper.readTree(gateResponse.body());
        assertThat(gate.path("preview").path("body").isObject()).isTrue();
        assertThat(gate.path("preview").path("byline").asString()).isNotBlank();
        assertThat(gate.path("checklist").path("passedCount").asInt()).isGreaterThan(0);

        JsonNode originalRow = findItem(gate, "originalDate");
        assertThat(originalRow.path("status").asText()).isEqualTo("passed");
        assertThat(originalRow.path("summary").asText()).contains("материал устарел");
    }

    @Test
    void mandatoryFindingBlocksChecklistRow() throws Exception {
        Article article = seedArticleWithVersion();
        Finding finding = dataManager.create(Finding.class);
        finding.setOffice(office);
        finding.setArticle(article);
        finding.setType(FindingType.REQUIREMENT);
        finding.setSeverity(FindingSeverity.MANDATORY);
        finding.setStatus(FindingStatus.OPEN);
        finding.setTitle("Must fix");
        dataManager.save(finding);

        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        JsonNode gate = objectMapper.readTree(client.get(
                "/api/v1/articles/" + article.getId() + "/release-gate", token).body());
        assertThat(gate.path("mandatoryOpenFindingsCount").asInt()).isEqualTo(1);
        assertThat(findItem(gate, "mandatoryFindings").path("status").asText()).isEqualTo("blocking");
    }

    private static JsonNode findItem(JsonNode gate, String id) {
        for (JsonNode item : gate.path("checklist").path("items")) {
            if (id.equals(item.path("id").asText())) {
                return item;
            }
        }
        throw new AssertionError("Missing checklist item " + id);
    }

    private Article seedArticleWithVersion() {
        String username = editorUser.getUsername();
        Article article = systemAuthenticator.withUser(username, () -> {
            Article created = articleService.create(
                    office.getId(),
                    "Gate article",
                    ArticleSource.PASTE,
                    null,
                    null,
                    "Preview text");
            created.setTranslationMode(TranslationMode.FULL);
            created.setState(ArticleState.REVIEW);
            return dataManager.save(created);
        });
        UUID articleId = article.getId();
        articleIds.add(articleId);
        systemAuthenticator.withUser(username, () ->
                versionService.commit(articleId, VersionReason.MANUAL, null, null, "v1"));
        return dataManager.load(Article.class).id(articleId).one();
    }

    private User createEditorUser(String prefix) {
        User user = dataManager.create(User.class);
        user.setUsername(prefix + "-" + System.nanoTime());
        user.setPassword("{noop}" + PASSWORD);
        user = dataManager.save(user);
        users.add(user);
        assignRole(user.getUsername(), MemberRole.CODE, RoleAssignmentRoleType.RESOURCE);
        assignRole(user.getUsername(), EditorRole.CODE, RoleAssignmentRoleType.RESOURCE);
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
        EditorialOffice o = dataManager.create(EditorialOffice.class);
        o.setName(name);
        o.setSlug(slugSuffix + "-" + System.nanoTime());
        o = dataManager.save(o);
        offices.add(o);
        return o;
    }

    private Membership createMembership(User user, EditorialOffice office, MembershipRole role) {
        Membership membership = dataManager.create(Membership.class);
        membership.setUser(user);
        membership.setOffice(office);
        membership.setRole(role);
        membership.setActive(true);
        membership = dataManager.save(membership);
        memberships.add(membership);
        return membership;
    }

    private void removeArticle(UUID articleId) {
        dataManager.load(ArticlePublication.class)
                .query("select p from editlab_ArticlePublication p where p.article.id = :id")
                .parameter("id", articleId)
                .list()
                .forEach(this::removeIgnoringMembershipRule);
        dataManager.load(Finding.class)
                .query("select f from editlab_Finding f where f.article.id = :id")
                .parameter("id", articleId)
                .list()
                .forEach(this::removeIgnoringMembershipRule);
        dataManager.load(Article.class).id(articleId).optional().ifPresent(article -> {
            article.setCurrentVersion(null);
            dataManager.save(article);
        });
        dataManager.load(TextVersion.class)
                .query("select v from editlab_TextVersion v where v.article.id = :id")
                .parameter("id", articleId)
                .list()
                .forEach(this::removeIgnoringMembershipRule);
        dataManager.load(Article.class).id(articleId).optional()
                .ifPresent(this::removeIgnoringMembershipRule);
    }

    private void removeIgnoringMembershipRule(Object entity) {
        try {
            dataManager.save(new SaveContext()
                    .removing(entity)
                    .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
        } catch (RuntimeException ignored) {
            // already removed
        }
    }
}