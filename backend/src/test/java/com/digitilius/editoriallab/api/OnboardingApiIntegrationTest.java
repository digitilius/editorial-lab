// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.conversion.MarkdownPasteConverter;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.service.VersionService;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.OnboardingState;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.WorkMode;
import com.digitilius.editoriallab.security.EditorRole;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.MemberRole;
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
import org.springframework.jdbc.core.JdbcTemplate;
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
class OnboardingApiIntegrationTest {

    private static final String PASSWORD = "secret";

    @Autowired
    DataManager dataManager;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    VersionService versionService;

    @Autowired
    MarkdownPasteConverter markdownPasteConverter;

    @Autowired
    DocumentProcessor documentProcessor;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Value("${local.server.port}")
    int port;

    PkceTestClient client;

    final List<RoleAssignmentEntity> roleAssignments = new ArrayList<>();
    final List<Membership> memberships = new ArrayList<>();
    final List<User> users = new ArrayList<>();
    final List<EditorialOffice> offices = new ArrayList<>();
    final List<Article> articles = new ArrayList<>();

    EditorialOffice office;
    User editorUser;
    User authorUser;

    @BeforeEach
    void setUp() {
        client = new PkceTestClient(port, objectMapper);
        office = createOffice("Onboarding office", "onb-office");
        editorUser = createEditorApiUser("onb-editor");
        authorUser = createApiUser("onb-author");
        memberships.add(createMembership(editorUser, office, MembershipRole.EDITOR, true));
        memberships.add(createMembership(authorUser, office, MembershipRole.AUTHOR, true));
        editorUser.setDefaultOffice(office);
        editorUser = dataManager.save(editorUser);
    }

    @AfterEach
    void tearDown() {
        for (EditorialOffice off : offices) {
            UUID officeId = off.getId();
            jdbcTemplate.update("update EDITLAB_EDITORIAL_OFFICE set DEMO_ARTICLE_ID = null where ID = ?", officeId);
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
        for (User u : users) {
            jdbcTemplate.update("delete from SEC_ROLE_ASSIGNMENT where USERNAME = ?", u.getUsername());
            jdbcTemplate.update("delete from EDITLAB_USER where ID = ?", u.getId());
        }
        articles.clear();
        roleAssignments.clear();
        memberships.clear();
        users.clear();
        offices.clear();
    }

    @Test
    void getMeLegacyUserHasNullOnboardingAndTeamWorkMode() throws Exception {
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        HttpResponse<String> response = client.get("/api/v1/me", token);
        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode body = objectMapper.readTree(response.body());
        assertThat(body.path("onboarding").isMissingNode() || body.path("onboarding").isNull()).isTrue();
        assertThat(body.path("memberships").get(0).path("office").path("workMode").asString()).isEqualTo("TEAM");
    }

    @Test
    void getMePendingOnboardingUser() throws Exception {
        editorUser.setOnboardingState(OnboardingState.PENDING);
        dataManager.save(editorUser);
        office.setWorkMode(WorkMode.SOLO);
        Article demo = createSavedDemoArticle("Demo", memberships.get(0));
        articles.add(demo);
        office.setDemoArticle(demo);
        dataManager.save(office);

        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        JsonNode me = objectMapper.readTree(client.get("/api/v1/me", token).body());
        assertThat(me.path("onboarding").path("state").asString()).isEqualTo("PENDING");
        assertThat(me.path("memberships").get(0).path("office").path("workMode").asString()).isEqualTo("SOLO");
        assertThat(me.path("memberships").get(0).path("office").path("demoArticleId").asString())
                .isEqualTo(demo.getId().toString());
    }

    @Test
    void patchOnboardingDoneAndWorkMode() throws Exception {
        editorUser.setOnboardingState(OnboardingState.PENDING);
        dataManager.save(editorUser);
        office.setWorkMode(WorkMode.SOLO);
        dataManager.save(office);

        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        String body = """
                {"state":"DONE","preferredStartFlow":"WRITER","workMode":"TEAM"}
                """;
        HttpResponse<String> response = client.patchJson("/api/v1/me/onboarding", token, body);
        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode me = objectMapper.readTree(response.body());
        assertThat(me.path("onboarding").path("state").asString()).isEqualTo("DONE");
        assertThat(me.path("onboarding").path("preferredStartFlow").asString()).isEqualTo("WRITER");
        assertThat(me.path("memberships").get(0).path("office").path("workMode").asString()).isEqualTo("TEAM");

        EditorialOffice reloaded = dataManager.load(EditorialOffice.class).id(office.getId()).one();
        assertThat(reloaded.getWorkMode()).isEqualTo(WorkMode.TEAM);
    }

    @Test
    void patchOnboardingRejectsPending() throws Exception {
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        HttpResponse<String> response = client.patchJson(
                "/api/v1/me/onboarding", token, "{\"state\":\"PENDING\"}");
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(client.readProblem(response).path("code").asString()).isEqualTo("VALIDATION");
    }

    @Test
    void patchOnboardingSkippedIsIdempotent() throws Exception {
        editorUser.setOnboardingState(OnboardingState.PENDING);
        dataManager.save(editorUser);
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        assertThat(client.patchJson("/api/v1/me/onboarding", token, "{\"state\":\"SKIPPED\"}").statusCode())
                .isEqualTo(200);
        assertThat(client.patchJson("/api/v1/me/onboarding", token, "{\"state\":\"SKIPPED\"}").statusCode())
                .isEqualTo(200);
    }

    @Test
    void patchOnboardingWorkModeSkippedForAuthor() throws Exception {
        authorUser.setDefaultOffice(office);
        authorUser.setOnboardingState(OnboardingState.PENDING);
        dataManager.save(authorUser);
        office.setWorkMode(WorkMode.SOLO);
        dataManager.save(office);

        String token = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);
        HttpResponse<String> response = client.patchJson(
                "/api/v1/me/onboarding", token, "{\"state\":\"DONE\",\"workMode\":\"TEAM\"}");
        assertThat(response.statusCode()).isEqualTo(200);

        EditorialOffice reloaded = dataManager.load(EditorialOffice.class).id(office.getId()).one();
        assertThat(reloaded.getWorkMode()).isEqualTo(WorkMode.SOLO);
    }

    @Test
    void patchOfficeWorkModeRequiresEditor() throws Exception {
        String authorToken = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);
        HttpResponse<String> forbidden = client.patchJson(
                "/api/v1/offices/" + office.getId() + "/work-mode",
                authorToken,
                "{\"workMode\":\"SOLO\"}");
        assertThat(forbidden.statusCode()).isEqualTo(403);
        assertThat(client.readProblem(forbidden).path("code").asString()).isEqualTo("ROLE_REQUIRED");

        String editorToken = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        HttpResponse<String> ok = client.patchJson(
                "/api/v1/offices/" + office.getId() + "/work-mode",
                editorToken,
                "{\"workMode\":\"SOLO\"}");
        assertThat(ok.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(ok.body()).path("workMode").asString()).isEqualTo("SOLO");
    }

    @Test
    void getArticleEnqueuesDemoChecksWhenMissing() throws Exception {
        office.setWorkMode(WorkMode.SOLO);
        Article demo = createSavedDemoArticle("Demo checks", memberships.get(0));
        articles.add(demo);
        versionService.commitFirstVersionAsHuman(demo.getId(), memberships.get(0).getId());
        office.setDemoArticle(demo);
        dataManager.save(office);

        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        HttpResponse<String> getArticle = client.get("/api/v1/articles/" + demo.getId(), token);
        assertThat(getArticle.statusCode()).isEqualTo(200);

        Long runs = dataManager.loadValue(
                        "select count(r) from editlab_CheckRun r where r.article.id = :articleId",
                        Long.class)
                .parameter("articleId", demo.getId())
                .one();
        assertThat(runs).isGreaterThan(0);
    }

    private Article createSavedDemoArticle(String title, Membership author) {
        String rawJson = markdownPasteConverter.toDocumentJson("Пример текста с  двойным пробелом.");
        String normalized = documentProcessor.normalize(rawJson).json();
        Article demo = dataManager.create(Article.class);
        demo.setOffice(office);
        demo.setTitle(title);
        demo.setState(ArticleState.DRAFT);
        demo.setAuthor(author);
        demo.setCurrentAssignee(author);
        demo.setSource(ArticleSource.PASTE);
        demo.setWorkingDraft(normalized);
        demo.setWorkingDraftDirty(false);
        demo.setDraftRevision(0);
        return dataManager.save(demo);
    }

    private User createApiUser(String prefix) {
        User user = dataManager.create(User.class);
        user.setUsername(prefix + "-" + System.nanoTime());
        user.setPassword("{noop}" + PASSWORD);
        user = dataManager.save(user);
        users.add(user);
        assignRole(user.getUsername(), MemberRole.CODE, RoleAssignmentRoleType.RESOURCE);
        assignRole(user.getUsername(), IsolationRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
        return user;
    }

    private User createEditorApiUser(String prefix) {
        User user = createApiUser(prefix);
        assignRole(user.getUsername(), EditorRole.CODE, RoleAssignmentRoleType.RESOURCE);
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

    private void removeOfficeArticles(EditorialOffice officeEntity) {
        dataManager.load(Article.class)
                .query("select a from editlab_Article a where a.office.id = :officeId")
                .parameter("officeId", officeEntity.getId())
                .list()
                .forEach(this::removeIgnoringMembershipRule);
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
            // already removed
        }
    }
}