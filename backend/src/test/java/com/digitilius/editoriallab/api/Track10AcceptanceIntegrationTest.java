// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.security.InviteAcceptRateLimiter;
import com.digitilius.editoriallab.checks.queue.CheckBlockJobHandler;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckRunStatus;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Invite;
import com.digitilius.editoriallab.entity.InviteRedemption;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.ModelConnection;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.OnboardingState;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.WorkMode;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.CheckRunsTestSupport;
import com.digitilius.editoriallab.test_support.OpenApiResponseValidator;
import com.digitilius.editoriallab.test_support.PkceTestClient;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import online.digitilius.llmconnection.entity.LlmConnection;
import online.digitilius.llmconnection.entity.LlmConnectionPurpose;
import online.digitilius.llmconnection.entity.LlmProviders;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Track 10.6 acceptance: invite link → register → login → onboarding → demo findings (typography +
 * deterministic style blocks; no LLM). Scheduler enabled with manual job drain (see Track 3 acceptance).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(
        properties = {
            "main.datasource.url=jdbc:hsqldb:mem:track10_invite_acceptance;DB_CLOSE_DELAY=-1;shutdown=true",
            "db-scheduler.enabled=true",
            "db-scheduler.polling-interval=PT1H",
            "db-scheduler.threads=1",
            "editorial.onboarding.invite-accept.rate-limit.max-attempts=100"
        })
class Track10AcceptanceIntegrationTest {

    private static final String PASSWORD = "track10-invite-pass-99";
    private static final Set<String> TYPOGRAPHY_TITLES = Set.of("Кавычки", "Тире", "Неразрывный пробел");

    private static final int TYPOGRAPHY_JOBS = 1;
    private static final int STYLE_JOBS_WITHOUT_STAMPS = 2;

    @Autowired
    DataManager dataManager;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    InviteAcceptRateLimiter rateLimiter;

    @Autowired
    CheckBlockJobHandler checkBlockJobHandler;

    @Value("${local.server.port}")
    int port;

    PkceTestClient client;

    final List<Invite> invites = new ArrayList<>();
    final List<ModelConnection> platformConnections = new ArrayList<>();
    final List<LlmConnection> llmConnections = new ArrayList<>();

    @BeforeEach
    void setUp() {
        rateLimiter.clear();
        client = new PkceTestClient(port, objectMapper);
    }

    @AfterEach
    void tearDown() {
        rateLimiter.clear();
        CheckRunsTestSupport.deleteAllCheckBlockScheduledTasks(jdbcTemplate);

        for (Invite invite : invites) {
            if (invite.getId() == null) {
                continue;
            }
            List<UUID> officeIds = jdbcTemplate.queryForList(
                    "select OFFICE_ID from EDITLAB_INVITE_REDEMPTION where INVITE_ID = ?",
                    UUID.class,
                    invite.getId());
            List<String> usernames = jdbcTemplate.queryForList(
                    """
                    select u.USERNAME from EDITLAB_USER u
                    join EDITLAB_INVITE_REDEMPTION r on r.USER_ID = u.ID
                    where r.INVITE_ID = ?
                    """,
                    String.class,
                    invite.getId());
            if (!officeIds.isEmpty()) {
                TestEventCleanup.deleteForOfficeIds(dataManager, officeIds);
                jdbcTemplate.update(
                        "delete from EDITLAB_USAGE_RECORD where OFFICE_ID in (" + sqlInPlaceholders(officeIds.size()) + ")",
                        officeIds.toArray());
            }
            jdbcTemplate.update("delete from EDITLAB_INVITE_REDEMPTION where INVITE_ID = ?", invite.getId());
            for (UUID officeId : officeIds) {
                jdbcTemplate.update(
                        "update EDITLAB_EDITORIAL_OFFICE set DEMO_ARTICLE_ID = null, CREATED_FROM_INVITE_ID = null where ID = ?",
                        officeId);
                jdbcTemplate.update("update EDITLAB_ARTICLE set CURRENT_VERSION_ID = null where OFFICE_ID = ?", officeId);
                jdbcTemplate.update("update EDITLAB_USER set DEFAULT_OFFICE_ID = null where DEFAULT_OFFICE_ID = ?", officeId);
                deleteFindingsForOffice(officeId);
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
        invites.clear();

        for (ModelConnection mc : platformConnections) {
            if (mc.getId() != null) {
                jdbcTemplate.update("delete from EDITLAB_MODEL_CONNECTION where ID = ?", mc.getId());
            }
        }
        platformConnections.clear();
        for (LlmConnection llm : llmConnections) {
            if (llm.getId() != null) {
                jdbcTemplate.update("delete from LLM_MODEL_CONNECTION where ID = ?", llm.getId());
            }
        }
        llmConnections.clear();
    }

    @Test
    void inviteOnboardingPath_endToEnd() throws Exception {
        ModelConnection platform = createPlatformModelConnection();
        Invite invite = createInvite(platform, new BigDecimal("500.00"));

        HttpResponse<String> preview =
                client.get("/api/v1/invites/" + invite.getToken(), null);
        assertThat(preview.statusCode()).isEqualTo(200);
        assertThat(preview.headers().firstValue(HttpHeaders.CACHE_CONTROL).orElse(""))
                .contains("no-store");
        JsonNode previewBody = objectMapper.readTree(preview.body());
        assertThat(previewBody.path("status").asString()).isEqualTo("VALID");
        assertThat(previewBody.has("maxUses")).isFalse();
        assertThat(previewBody.has("usedCount")).isFalse();

        String email = "track10-" + System.nanoTime() + "@example.com";
        String acceptJson =
                """
                {"name":"Track Ten","email":"%s","password":"%s"}
                """
                        .formatted(email, PASSWORD);
        HttpResponse<String> accept =
                client.postJson("/api/v1/invites/" + invite.getToken() + "/accept", null, acceptJson);
        assertThat(accept.statusCode()).isEqualTo(201);
        JsonNode acceptBody = objectMapper.readTree(accept.body());
        assertThat(acceptBody.path("username").asString()).isEqualTo(email.toLowerCase());
        assertThat(acceptBody.path("loginHint").asString()).isEqualTo(email);

        User user = dataManager.load(User.class)
                .query("select u from editlab_User u where u.username = :username")
                .parameter("username", email.toLowerCase())
                .one();
        EditorialOffice office = dataManager.load(EditorialOffice.class)
                .query("select o from editlab_EditorialOffice o where o.createdFromInvite.id = :inviteId")
                .parameter("inviteId", invite.getId())
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE)
                        .add("createdFromInvite", FetchPlan.BASE)
                        .add("demoArticle", FetchPlan.BASE))
                .one();
        assertThat(user.getOnboardingState()).isEqualTo(OnboardingState.PENDING);
        assertThat(office.getCreatedFromInvite().getId()).isEqualTo(invite.getId());
        assertThat(office.getWorkMode()).isEqualTo(WorkMode.SOLO);
        assertThat(office.getMonthlyLimitRub()).isEqualByComparingTo("500.00");
        assertThat(office.getDemoArticle()).isNotNull();

        Membership membership = dataManager.load(Membership.class)
                .query("select m from editlab_Membership m where m.user.id = :userId and m.office.id = :officeId")
                .parameter("userId", user.getId())
                .parameter("officeId", office.getId())
                .one();
        assertThat(membership.getRole()).isEqualTo(MembershipRole.EDITOR);

        OfficeSettings settings = dataManager.load(OfficeSettings.class)
                .query("select s from editlab_OfficeSettings s where s.office.id = :officeId")
                .parameter("officeId", office.getId())
                .one();
        assertThat(settings.getEnabledChecks()).isEqualTo("typography,style");
        assertThat(settings.getDefaultModelConnection().getId()).isEqualTo(platform.getId());

        Article demoArticle = dataManager.load(Article.class)
                .id(office.getDemoArticle().getId())
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE).add("currentVersion", FetchPlan.BASE))
                .one();
        assertThat(demoArticle.getTitle()).isEqualTo("Пример: как редактор видит замечания");
        assertThat(demoArticle.getCurrentVersion().getNumber()).isEqualTo(1);

        Long demoCheckRunCount = dataManager.loadValue(
                        "select count(r) from editlab_CheckRun r where r.article.id = :articleId",
                        Long.class)
                .parameter("articleId", demoArticle.getId())
                .one();
        assertThat(demoCheckRunCount).isEqualTo(2L);

        assertThat(dataManager.load(InviteRedemption.class)
                        .query("select r from editlab_InviteRedemption r where r.invite.id = :inviteId")
                        .parameter("inviteId", invite.getId())
                        .list())
                .hasSize(1);

        String accessToken = client.obtainAccessToken(email, PASSWORD);
        assertThat(accessToken).isNotBlank();

        HttpResponse<String> meGet = client.get("/api/v1/me", accessToken);
        assertThat(meGet.statusCode()).isEqualTo(200);
        JsonNode me = objectMapper.readTree(meGet.body());
        UUID demoArticleId = UUID.fromString(me.path("memberships")
                .get(0)
                .path("office")
                .path("demoArticleId")
                .asString());
        assertThat(demoArticleId).isEqualTo(demoArticle.getId());
        assertThat(me.path("onboarding").path("state").asString()).isEqualTo("PENDING");
        assertThat(me.path("memberships").get(0).path("office").path("workMode").asString())
                .isEqualTo("SOLO");

        HttpResponse<String> onboardingPatch = client.patchJson(
                "/api/v1/me/onboarding", accessToken, "{\"state\":\"DONE\"}");
        assertThat(onboardingPatch.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(onboardingPatch.body()).path("onboarding").path("state").asString())
                .isEqualTo("DONE");
        JsonNode meAfter = objectMapper.readTree(client.get("/api/v1/me", accessToken).body());
        assertThat(meAfter.path("onboarding").path("state").asString()).isEqualTo("DONE");

        HttpResponse<String> articleGet = client.get("/api/v1/articles/" + demoArticleId, accessToken);
        assertThat(articleGet.statusCode()).isEqualTo(200);

        List<CheckRun> demoRuns = dataManager.load(CheckRun.class)
                .query("select r from editlab_CheckRun r where r.article.id = :articleId order by r.checkType")
                .parameter("articleId", demoArticleId)
                .list();
        assertThat(demoRuns).hasSize(2);

        for (CheckRun run : demoRuns) {
            int expectedJobs =
                    switch (run.getCheckType().name().toLowerCase()) {
                        case "typography" -> TYPOGRAPHY_JOBS;
                        case "style" -> STYLE_JOBS_WITHOUT_STAMPS;
                        default -> throw new IllegalStateException("unexpected run: " + run.getCheckType());
                    };
            CheckRunsTestSupport.assertQueuedJobsExist(jdbcTemplate, run.getId(), expectedJobs);
            CheckRunsTestSupport.drainQueuedJobsForRun(jdbcTemplate, checkBlockJobHandler, run.getId());
            CheckRun drained = dataManager.load(CheckRun.class).id(run.getId()).one();
            assertThat(drained.getStatus()).isEqualTo(CheckRunStatus.DONE);
        }

        String findingsPath = "/articles/" + demoArticleId + "/findings";
        HttpResponse<String> findingsResponse = client.get("/api/v1" + findingsPath, accessToken);
        assertThat(findingsResponse.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(findingsPath, findingsResponse);
        JsonNode findings = objectMapper.readTree(findingsResponse.body());
        assertThat(findings).isNotEmpty();

        assertThat(arrayStream(findings).anyMatch(f -> "typography".equals(f.path("type").asString())
                        && f.path("autoFix").asBoolean()
                        && TYPOGRAPHY_TITLES.contains(f.path("title").asString())))
                .isTrue();

        boolean hasStyleFinding =
                arrayStream(findings).anyMatch(f -> "style".equals(f.path("type").asString()));
        assertThat(hasStyleFinding).isTrue();

        String secondEmail = "track10-second-" + System.nanoTime() + "@example.com";
        String secondJson =
                """
                {"name":"Other","email":"%s","password":"%s"}
                """
                        .formatted(secondEmail, PASSWORD);
        HttpResponse<String> secondAccept =
                client.postJson("/api/v1/invites/" + invite.getToken() + "/accept", null, secondJson);
        assertThat(secondAccept.statusCode()).isEqualTo(410);
        assertThat(objectMapper.readTree(secondAccept.body()).path("code").asString())
                .isEqualTo(ErrorCode.INVITE_NOT_AVAILABLE.name());

        HttpResponse<String> previewAfter = client.get("/api/v1/invites/" + invite.getToken(), null);
        assertThat(objectMapper.readTree(previewAfter.body()).path("status").asString())
                .isEqualTo("EXHAUSTED");
    }

    private ModelConnection createPlatformModelConnection() {
        LlmConnection llm = dataManager.create(LlmConnection.class);
        llm.setCode("track10-llm-" + System.nanoTime());
        llm.setName("Track10 platform LLM");
        llm.setEnabled(true);
        llm.setProvider(LlmProviders.OPENAI_COMPATIBLE);
        llm.setPurpose(LlmConnectionPurpose.CHAT);
        llm.setApiKey("sk-track10-test");
        llm.setChatModel("gpt-4o-mini");
        llm = dataManager.save(llm);
        llmConnections.add(llm);

        ModelConnection mc = dataManager.create(ModelConnection.class);
        mc.setLlmConnection(llm);
        mc.setActive(true);
        mc = dataManager.save(mc);
        platformConnections.add(mc);
        return mc;
    }

    private Invite createInvite(ModelConnection platform, BigDecimal monthlyLimitRub) {
        Invite invite = dataManager.create(Invite.class);
        invite.setMaxUses(1);
        invite.setUsedCount(0);
        invite.setDefaultWorkMode(WorkMode.SOLO);
        invite.setModelConnection(platform);
        invite.setMonthlyLimitRub(monthlyLimitRub);
        invite = dataManager.save(invite);
        invites.add(invite);
        return invite;
    }

    private static Stream<JsonNode> arrayStream(JsonNode array) {
        return StreamSupport.stream(array.spliterator(), false);
    }

    private static String sqlInPlaceholders(int count) {
        return String.join(",", java.util.Collections.nCopies(count, "?"));
    }

    private void deleteFindingsForOffice(UUID officeId) {
        jdbcTemplate.update(
                """
                delete from EDITLAB_SOURCE where FINDING_ID in (
                    select ID from EDITLAB_FINDING where OFFICE_ID = ?
                )
                """,
                officeId);
        jdbcTemplate.update("delete from EDITLAB_ANCHOR where OFFICE_ID = ?", officeId);
        jdbcTemplate.update("delete from EDITLAB_FINDING where OFFICE_ID = ?", officeId);
        jdbcTemplate.update("delete from EDITLAB_LLM_TRACE where OFFICE_ID = ?", officeId);
    }
}