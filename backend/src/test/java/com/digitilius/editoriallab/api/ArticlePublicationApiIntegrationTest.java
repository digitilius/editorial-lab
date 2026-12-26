// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticlePublication;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.Digest;
import com.digitilius.editoriallab.entity.DigestItem;
import com.digitilius.editoriallab.entity.DigestStatus;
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
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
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
class ArticlePublicationApiIntegrationTest {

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
    User outsiderUser;
    EditorialOffice office;
    EditorialOffice foreignOffice;

    @BeforeEach
    void setUp() {
        client = new PkceTestClient(port, objectMapper);
        office = createOffice("Publication API", "pub-api");
        foreignOffice = createOffice("Foreign", "pub-foreign");
        editorUser = createUser("pub-editor", true);
        authorUser = createUser("pub-author", false);
        outsiderUser = createUser("pub-outsider", false);
        memberships.add(createMembership(editorUser, office, MembershipRole.EDITOR));
        memberships.add(createMembership(authorUser, office, MembershipRole.AUTHOR));
        memberships.add(createMembership(outsiderUser, foreignOffice, MembershipRole.AUTHOR));
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.prepareOfficeTeardown(dataManager, offices);
        articleIds.forEach(this::removeArticle);
        offices.forEach(this::removeOfficeArticles);
        offices.forEach(this::removeOfficeDigests);
        roleAssignments.forEach(this::removeIgnoringMembershipRule);
        memberships.forEach(this::removeIgnoringMembershipRule);
        users.forEach(this::removeIgnoringMembershipRule);
        offices.forEach(this::removeIgnoringMembershipRule);
    }

    @Test
    void getWithoutPersistedRowReturnsDefaultsWithoutWrite() throws Exception {
        Article article = seedTranslationArticle();
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        HttpResponse<String> response = client.get("/api/v1/articles/" + article.getId() + "/publication", token);
        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode body = objectMapper.readTree(response.body());
        assertThat(body.path("articleId").asText()).isEqualTo(article.getId().toString());
        assertThat(body.path("categories").size()).isZero();
        assertThat(body.path("aiDisclosure").asBoolean()).isFalse();
        assertThat(body.path("originalPublishedAt").asText()).contains("2020");

        long count = dataManager.loadValue(
                        "select count(p) from editlab_ArticlePublication p where p.article.id = :id",
                        Long.class)
                .parameter("id", article.getId())
                .one();
        assertThat(count).isZero();
    }

    @Test
    void putUpsertsAndAuthorForbidden() throws Exception {
        Article article = seedTranslationArticle();
        String editorToken = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        String putBody = """
                {"articleId":"%s","attribution":"Attr","categories":["a","b","c"],"tags":["x","y"],"aiDisclosure":true}
                """.formatted(article.getId());
        HttpResponse<String> put = client.putJson(
                "/api/v1/articles/" + article.getId() + "/publication", editorToken, putBody);
        assertThat(put.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(put.body()).path("aiDisclosure").asBoolean()).isTrue();

        String authorToken = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);
        HttpResponse<String> forbidden = client.putJson(
                "/api/v1/articles/" + article.getId() + "/publication", authorToken, putBody);
        assertThat(forbidden.statusCode()).isEqualTo(403);
    }

    @Test
    void foreignOfficeMemberGetsNotFound() throws Exception {
        Article article = seedTranslationArticle();
        String token = client.obtainAccessToken(outsiderUser.getUsername(), PASSWORD);
        HttpResponse<String> response = client.get("/api/v1/articles/" + article.getId() + "/publication", token);
        assertThat(response.statusCode()).isEqualTo(404);
    }

    private Article seedTranslationArticle() {
        Digest digest = dataManager.create(Digest.class);
        digest.setOffice(office);
        digest.setProcessKey("digestCycle");
        digest.setStatus(DigestStatus.COMPLETED);
        digest = dataManager.save(digest);
        DigestItem item = dataManager.create(DigestItem.class);
        item.setDigest(digest);
        item.setTitle("Source");
        item.setPublishedAt(OffsetDateTime.parse("2020-01-15T10:00:00Z"));
        item = dataManager.save(item);

        Membership author = memberships.stream()
                .filter(m -> m.getUser().getId().equals(authorUser.getId()))
                .findFirst()
                .orElseThrow();
        Article article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Tr");
        article.setAuthor(author);
        article.setState(ArticleState.REVIEW);
        article.setDigestItem(item);
        article.setTranslationMode(com.digitilius.editoriallab.entity.TranslationMode.FULL);
        article = dataManager.save(article);
        articleIds.add(article.getId());
        return article;
    }

    private User createUser(String prefix, boolean editor) {
        User user = dataManager.create(User.class);
        user.setUsername(prefix + "-" + System.nanoTime());
        user.setPassword("{noop}" + PASSWORD);
        user = dataManager.save(user);
        users.add(user);
        assignRole(user.getUsername(), MemberRole.CODE, RoleAssignmentRoleType.RESOURCE);
        assignRole(user.getUsername(), IsolationRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
        assignRole(user.getUsername(), OwnArticlesRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
        if (editor) {
            assignRole(user.getUsername(), EditorRole.CODE, RoleAssignmentRoleType.RESOURCE);
        }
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
        return dataManager.save(membership);
    }

    private void removeArticle(UUID articleId) {
        dataManager.load(ArticlePublication.class)
                .query("select p from editlab_ArticlePublication p where p.article.id = :id")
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

    private void removeOfficeArticles(EditorialOffice office) {
        dataManager.load(Article.class)
                .query("select a from editlab_Article a where a.office.id = :officeId")
                .parameter("officeId", office.getId())
                .list()
                .forEach(a -> removeArticle(a.getId()));
    }

    private void removeOfficeDigests(EditorialOffice office) {
        dataManager.load(Article.class)
                .query("select a from editlab_Article a where a.office.id = :officeId and a.digestItem is not null")
                .parameter("officeId", office.getId())
                .list()
                .forEach(a -> {
                    a.setDigestItem(null);
                    dataManager.save(a);
                });
        dataManager.load(Digest.class)
                .query("select d from editlab_Digest d where d.office.id = :officeId")
                .parameter("officeId", office.getId())
                .list()
                .forEach(digest -> {
                    dataManager.load(DigestItem.class)
                            .query("select i from editlab_DigestItem i where i.digest.id = :id")
                            .parameter("id", digest.getId())
                            .list()
                            .forEach(this::removeIgnoringMembershipRule);
                    removeIgnoringMembershipRule(digest);
                });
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