// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.api.security.InviteAcceptRateLimiter;
import com.digitilius.editoriallab.checks.queue.CheckBlockJobHandler;
import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckRunStatus;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Invite;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.ModelConnection;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.Purpose;
import com.digitilius.editoriallab.entity.UsageKind;
import com.digitilius.editoriallab.entity.UsageRecord;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.WorkMode;
import com.digitilius.editoriallab.llm.Track10QuotaAcceptanceTestConfig;
import com.digitilius.editoriallab.security.EditorRole;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.security.OwnArticlesRole;
import com.digitilius.editoriallab.security.UiMinimalRole;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.CheckRunsTestSupport;
import com.digitilius.editoriallab.test_support.PkceTestClient;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
import java.io.InputStream;
import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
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
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static com.digitilius.editoriallab.llm.Track10QuotaAcceptanceTestConfig.enqueueReturn;
import static com.digitilius.editoriallab.llm.Track10QuotaAcceptanceTestConfig.invokerStepsRemaining;
import static com.digitilius.editoriallab.llm.Track10QuotaAcceptanceTestConfig.resetInvoker;
import static com.digitilius.editoriallab.service.UsageMonthlyTotalsService.USAGE_REPORT_ZONE;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Quota acceptance over HTTP: invited offices over monthly shared-key limit fail LLM style blocks before
 * {@link com.digitilius.editoriallab.llm.ModelInvoker} runs; manually created offices are not capped.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Import(Track10QuotaAcceptanceTestConfig.class)
@TestPropertySource(
        properties = {
            "main.datasource.url=jdbc:hsqldb:mem:track10_invite_quota;DB_CLOSE_DELAY=-1;shutdown=true",
            "db-scheduler.enabled=true",
            "db-scheduler.polling-interval=PT1H",
            "db-scheduler.threads=1",
            "editorial.onboarding.invite-accept.rate-limit.max-attempts=100",
            "editorial-lab.checks.style.stamps.enabled=true"
        })
class Track10InviteQuotaAcceptanceIntegrationTest {

    private static final String PASSWORD = "track10-quota-pass-99";
    private static final BigDecimal MONTHLY_LIMIT = new BigDecimal("10.00");
    private static final int STYLE_JOBS_WITH_STAMPS = 3;
    private static final String EMPTY_STAMPS_JSON = "{\"items\":[]}";

    @Autowired
    DataManager dataManager;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    DocumentProcessor documentProcessor;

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
    final List<UsageRecord> usageRecords = new ArrayList<>();
    final List<UUID> manualOfficeIds = new ArrayList<>();
    final List<String> manualUsernames = new ArrayList<>();
    final List<RoleAssignmentEntity> roleAssignments = new ArrayList<>();

    @BeforeEach
    void setUp() {
        rateLimiter.clear();
        resetInvoker();
        client = new PkceTestClient(port, objectMapper);
    }

    @AfterEach
    void tearDown() {
        rateLimiter.clear();
        resetInvoker();
        CheckRunsTestSupport.deleteAllCheckBlockScheduledTasks(jdbcTemplate);

        for (UsageRecord record : usageRecords) {
            if (record.getId() != null) {
                jdbcTemplate.update("delete from EDITLAB_USAGE_RECORD where ID = ?", record.getId());
            }
        }
        usageRecords.clear();

        cleanupInvites();

        if (!manualOfficeIds.isEmpty()) {
            TestEventCleanup.deleteForOfficeIds(dataManager, manualOfficeIds);
            for (UUID officeId : manualOfficeIds) {
                jdbcTemplate.update(
                        "update EDITLAB_EDITORIAL_OFFICE set DEMO_ARTICLE_ID = null, CREATED_FROM_INVITE_ID = null where ID = ?",
                        officeId);
                jdbcTemplate.update("update EDITLAB_ARTICLE set CURRENT_VERSION_ID = null where OFFICE_ID = ?", officeId);
                jdbcTemplate.update("update EDITLAB_USER set DEFAULT_OFFICE_ID = null where DEFAULT_OFFICE_ID = ?", officeId);
                jdbcTemplate.update("delete from EDITLAB_USAGE_RECORD where OFFICE_ID = ?", officeId);
                deleteFindingsForOffice(officeId);
                jdbcTemplate.update("delete from EDITLAB_CHECK_RUN where OFFICE_ID = ?", officeId);
                jdbcTemplate.update("delete from EDITLAB_TEXT_VERSION where OFFICE_ID = ?", officeId);
                jdbcTemplate.update("delete from EDITLAB_EVENT where OFFICE_ID = ?", officeId);
                jdbcTemplate.update("delete from EDITLAB_ARTICLE where OFFICE_ID = ?", officeId);
                jdbcTemplate.update("delete from EDITLAB_OFFICE_SETTINGS where OFFICE_ID = ?", officeId);
                jdbcTemplate.update("delete from EDITLAB_MEMBERSHIP where OFFICE_ID = ?", officeId);
                jdbcTemplate.update("delete from EDITLAB_EDITORIAL_OFFICE where ID = ?", officeId);
            }
            manualOfficeIds.clear();
        }
        for (String username : manualUsernames) {
            jdbcTemplate.update("delete from SEC_ROLE_ASSIGNMENT where USERNAME = ?", username);
            jdbcTemplate.update("delete from EDITLAB_USER where USERNAME = ?", username);
        }
        manualUsernames.clear();
        roleAssignments.clear();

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
    void invitedOfficeOverSharedLimit_blocksStyleLlmRunBeforeModelCall() throws Exception {
        ModelConnection platform = createPlatformModelConnection();
        Invite invite = createInvite(platform, MONTHLY_LIMIT);

        String email = "quota-invited-" + System.nanoTime() + "@example.com";
        HttpResponse<String> accept = client.postJson(
                "/api/v1/invites/" + invite.getToken() + "/accept",
                null,
                acceptBody(email));
        assertThat(accept.statusCode()).isEqualTo(201);

        String token = client.obtainAccessToken(email, PASSWORD);
        UUID demoArticleId = UUID.fromString(objectMapper.readTree(client.get("/api/v1/me", token).body())
                .path("memberships")
                .get(0)
                .path("office")
                .path("demoArticleId")
                .asString());
        UUID officeId = UUID.fromString(objectMapper.readTree(client.get("/api/v1/me", token).body())
                .path("memberships")
                .get(0)
                .path("office")
                .path("id")
                .asString());

        drainExistingDemoRuns(demoArticleId);

        EditorialOffice office = dataManager.load(EditorialOffice.class).id(officeId).one();
        seedSharedUsage(office, MONTHLY_LIMIT, platform);

        enqueueReturn(EMPTY_STAMPS_JSON, 5, 5);
        int invokerStepsBefore = invokerStepsRemaining();

        UUID styleRunId = startStyleRun(token, demoArticleId);
        CheckRunsTestSupport.assertQueuedJobsExist(jdbcTemplate, styleRunId, STYLE_JOBS_WITH_STAMPS);
        CheckRunsTestSupport.drainQueuedJobsForRun(jdbcTemplate, checkBlockJobHandler, styleRunId);

        CheckRun run = dataManager.load(CheckRun.class).id(styleRunId).one();
        assertThat(run.getStatus()).isEqualTo(CheckRunStatus.FAILED);
        assertThat(run.getError()).isNotBlank();
        assertThat(run.getError().toLowerCase()).contains("quota");
        assertThat(invokerStepsRemaining()).isEqualTo(invokerStepsBefore);
    }

    @Test
    void manualOfficeOverSameSpend_allowsStyleLlmRunAndInvokesStub() throws Exception {
        ModelConnection platform = createPlatformModelConnection();
        ManualOfficeFixture fixture = createManualOfficeWithEditor(platform, MONTHLY_LIMIT);
        seedSharedUsage(fixture.office(), MONTHLY_LIMIT, platform);

        enqueueReturn(EMPTY_STAMPS_JSON, 5, 5);

        UUID articleId = createArticleViaApi(fixture.token(), fixture.office().getId(), "Quota contrast");
        commitExampleDocument(fixture.token(), articleId);

        UUID styleRunId = startStyleRun(fixture.token(), articleId);
        CheckRunsTestSupport.assertQueuedJobsExist(jdbcTemplate, styleRunId, STYLE_JOBS_WITH_STAMPS);
        CheckRunsTestSupport.drainQueuedJobsForRun(jdbcTemplate, checkBlockJobHandler, styleRunId);

        CheckRun run = dataManager.load(CheckRun.class).id(styleRunId).one();
        assertThat(run.getStatus()).isEqualTo(CheckRunStatus.DONE);
        assertThat(invokerStepsRemaining()).isZero();

        HttpResponse<String> runGet = client.get("/api/v1/runs/" + styleRunId, fixture.token());
        JsonNode blocks = objectMapper.readTree(runGet.body()).path("report").path("blocks");
        assertThat(blocks.path("style.stamps").path("status").asString()).isEqualTo("done");
    }

    private void drainExistingDemoRuns(UUID demoArticleId) {
        List<CheckRun> runs = dataManager.load(CheckRun.class)
                .query("select r from editlab_CheckRun r where r.article.id = :articleId")
                .parameter("articleId", demoArticleId)
                .list();
        for (CheckRun run : runs) {
            CheckRunsTestSupport.drainQueuedJobsForRun(jdbcTemplate, checkBlockJobHandler, run.getId());
        }
    }

    private UUID startStyleRun(String token, UUID articleId) throws Exception {
        String path = "/articles/" + articleId + "/runs";
        String body = "{\"types\":[\"style\"],\"scope\":\"full\",\"selfCheck\":true}";
        HttpResponse<String> response = client.postJson("/api/v1" + path, token, body);
        assertThat(response.statusCode()).isEqualTo(202);
        return UUID.fromString(objectMapper.readTree(response.body()).get(0).path("id").asString());
    }

    private ManualOfficeFixture createManualOfficeWithEditor(ModelConnection platform, BigDecimal limit) throws Exception {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Manual quota office");
        office.setSlug("track10-manual-" + System.nanoTime());
        office.setMonthlyLimitRub(limit);
        office = dataManager.save(office);
        manualOfficeIds.add(office.getId());

        OfficeSettings settings = dataManager.create(OfficeSettings.class);
        settings.setOffice(office);
        settings.setEnabledChecks("typography,style");
        settings.setDefaultModelConnection(platform);
        dataManager.save(settings);

        User user = dataManager.create(User.class);
        String username = "track10-manual-" + System.nanoTime();
        user.setUsername(username);
        user.setPassword("{noop}" + PASSWORD);
        user.setDefaultOffice(office);
        user = dataManager.save(user);
        manualUsernames.add(username);

        Membership membership = dataManager.create(Membership.class);
        membership.setUser(user);
        membership.setOffice(office);
        membership.setRole(MembershipRole.EDITOR);
        membership.setActive(true);
        dataManager.save(membership);

        assignRole(username, MemberRole.CODE, RoleAssignmentRoleType.RESOURCE);
        assignRole(username, EditorRole.CODE, RoleAssignmentRoleType.RESOURCE);
        assignRole(username, IsolationRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
        assignRole(username, OwnArticlesRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
        assignRole(username, UiMinimalRole.CODE, RoleAssignmentRoleType.RESOURCE);

        String token = client.obtainAccessToken(username, PASSWORD);
        return new ManualOfficeFixture(office, token);
    }

    private void seedSharedUsage(EditorialOffice office, BigDecimal costRub, ModelConnection connection) {
        UsageRecord record = dataManager.create(UsageRecord.class);
        record.setOffice(office);
        record.setConnection(connection);
        record.setAt(currentMonth());
        record.setCostRub(costRub);
        record.setOwnKey(false);
        record.setKind(UsageKind.TOKENS);
        record.setPurpose(Purpose.CHECK);
        record.setInputTokens(1);
        record.setOutputTokens(1);
        record.setSearchCalls(0);
        record.setEstimated(false);
        record = dataManager.save(record);
        usageRecords.add(record);
    }

    private UUID createArticleViaApi(String token, UUID officeId, String title) throws Exception {
        String body = """
                {"office":"%s","title":%s,"source":"paste","text":"body"}
                """
                .formatted(officeId, objectMapper.writeValueAsString(title));
        HttpResponse<String> response = client.postJson("/api/v1/articles", token, body);
        assertThat(response.statusCode()).isEqualTo(201);
        return UUID.fromString(objectMapper.readTree(response.body()).path("id").asString());
    }

    private void commitExampleDocument(String token, UUID articleId) throws Exception {
        String json = documentProcessor.normalize(loadExampleDocument()).json();
        int revision = objectMapper.readTree(
                        client.get("/api/v1/articles/" + articleId + "/draft", token).body())
                .path("revision")
                .asInt();
        client.putJson(
                "/api/v1/articles/" + articleId + "/draft",
                token,
                "{\"revision\":" + revision + ",\"doc\":" + json + "}");
        HttpResponse<String> commit = client.postJson("/api/v1/articles/" + articleId + "/versions", token, "{}");
        assertThat(commit.statusCode()).isEqualTo(201);
    }

    private String loadExampleDocument() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/documents/document-example.json")) {
            assertThat(in).isNotNull();
            JsonNode doc = objectMapper.readTree(in);
            removeTopLevelBlock(doc, "b_f1a0000006");
            return objectMapper.writeValueAsString(doc);
        }
    }

    private static void removeTopLevelBlock(JsonNode doc, String blockId) {
        var content = (tools.jackson.databind.node.ArrayNode) doc.get("content");
        var iterator = content.iterator();
        while (iterator.hasNext()) {
            JsonNode node = iterator.next();
            JsonNode attrs = node.get("attrs");
            if (attrs != null && blockId.equals(attrs.path("blockId").asString(null))) {
                iterator.remove();
                return;
            }
        }
        throw new IllegalArgumentException("Block not found: " + blockId);
    }

    private ModelConnection createPlatformModelConnection() {
        LlmConnection llm = dataManager.create(LlmConnection.class);
        llm.setCode("track10-quota-llm-" + System.nanoTime());
        llm.setName("Track10 quota LLM");
        llm.setEnabled(true);
        llm.setProvider(LlmProviders.OPENAI_COMPATIBLE);
        llm.setPurpose(LlmConnectionPurpose.CHAT);
        llm.setApiKey("sk-track10-quota");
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

    private String acceptBody(String email) {
        return """
                {"name":"Quota User","email":"%s","password":"%s"}
                """
                .formatted(email, PASSWORD);
    }

    private void assignRole(String username, String roleCode, String roleType) {
        RoleAssignmentEntity assignment = dataManager.create(RoleAssignmentEntity.class);
        assignment.setUsername(username);
        assignment.setRoleCode(roleCode);
        assignment.setRoleType(roleType);
        roleAssignments.add(dataManager.save(assignment));
    }

    private void cleanupInvites() {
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
            }
            jdbcTemplate.update("delete from EDITLAB_INVITE_REDEMPTION where INVITE_ID = ?", invite.getId());
            for (UUID officeId : officeIds) {
                jdbcTemplate.update(
                        "update EDITLAB_EDITORIAL_OFFICE set DEMO_ARTICLE_ID = null, CREATED_FROM_INVITE_ID = null where ID = ?",
                        officeId);
                jdbcTemplate.update("update EDITLAB_ARTICLE set CURRENT_VERSION_ID = null where OFFICE_ID = ?", officeId);
                jdbcTemplate.update("update EDITLAB_USER set DEFAULT_OFFICE_ID = null where DEFAULT_OFFICE_ID = ?", officeId);
                jdbcTemplate.update("delete from EDITLAB_USAGE_RECORD where OFFICE_ID = ?", officeId);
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
    }

    private static OffsetDateTime currentMonth() {
        return YearMonth.now(USAGE_REPORT_ZONE).atDay(10).atStartOfDay(USAGE_REPORT_ZONE).toOffsetDateTime();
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

    private record ManualOfficeFixture(EditorialOffice office, String token) {}
}