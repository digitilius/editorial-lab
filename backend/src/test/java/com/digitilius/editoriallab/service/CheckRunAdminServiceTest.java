// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.checks.engine.CheckRunReportService;
import com.digitilius.editoriallab.checks.queue.CheckBlockJobPayload;
import com.digitilius.editoriallab.checks.queue.CheckBlockJobPayloadCodec;
import com.digitilius.editoriallab.checks.queue.CheckBlockTaskNames;
import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.document.NormalizedDocument;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.BasicEntity;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckRunStatus;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.RunScope;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.VersionReason;
import com.digitilius.editoriallab.scheduler.ApplicationTaskEnqueue;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.security.UserRepository;
import io.jmix.data.PersistenceHints;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(
        properties = {
            "db-scheduler.enabled=true",
            "db-scheduler.polling-interval=PT1H",
            "db-scheduler.threads=1"
        })
class CheckRunAdminServiceTest {

    static final String FAILED_BLOCK_ID = "step714.failed.block";
    static final String OK_BLOCK_ID = "step714.ok.block";

    @Autowired
    CheckRunAdminService checkRunAdminService;

    @Autowired
    CheckRunReportService reportService;

    @Autowired
    ApplicationTaskEnqueue applicationTaskEnqueue;

    @Autowired
    CheckBlockJobPayloadCodec jobPayloadCodec;

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    @Autowired
    DocumentProcessor documentProcessor;

    @Autowired
    JdbcTemplate jdbcTemplate;

    EditorialOffice office;
    Membership membership;
    Article article;
    TextVersion version;
    String instancePrefix;

    @AfterEach
    void cleanup() {
        if (instancePrefix != null) {
            jdbcTemplate.update(
                    "DELETE FROM scheduled_tasks WHERE task_instance LIKE ?",
                    instancePrefix + "%");
        }
        jdbcTemplate.update(
                "DELETE FROM scheduled_tasks WHERE task_name = ? AND task_instance LIKE ?",
                CheckBlockTaskNames.EXECUTE_BLOCK,
                "step714%");
        if (office != null) {
            List<CheckRun> runs = dataManager.load(CheckRun.class)
                    .query("select r from editlab_CheckRun r where r.office.id = :officeId")
                    .parameter("officeId", office.getId())
                    .list();
            if (!runs.isEmpty()) {
                dataManager.save(new SaveContext()
                        .removing(runs)
                        .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
            }
            TestEventCleanup.deleteForOffices(dataManager, List.of(office));
        }
        removeFresh(version);
        removeFresh(article);
        removeFresh(membership);
        removeFresh(office);
        office = null;
        instancePrefix = null;
    }

    @Test
    void retryRun_requeuesFailedBlockOnly() throws IOException {
        UUID runId = seedFailedRunWithMixedBlocks();
        instancePrefix = runId + ":";

        assertThat(checkRunAdminService.retryRun(runId)).isEqualTo(CheckRunAdminOperationResult.SUCCESS);

        CheckRun reloaded = dataManager.load(CheckRun.class).id(runId).one();
        assertThat(reloaded.getStatus()).isEqualTo(CheckRunStatus.QUEUED);
        assertThat(reloaded.getError()).isNull();

        ObjectNode report = reportService.parseReport(reloaded.getReport());
        assertThat(reportService.blockStatus(report, FAILED_BLOCK_ID)).isEqualTo("pending");
        assertThat(reportService.blockStatus(report, OK_BLOCK_ID)).isEqualTo("ok");

        List<String> instances = jdbcTemplate.queryForList(
                "SELECT task_instance FROM scheduled_tasks WHERE task_name = ? AND task_instance LIKE ?",
                String.class,
                CheckBlockTaskNames.EXECUTE_BLOCK,
                runId + ":%");
        assertThat(instances).containsExactly(runId + ":" + FAILED_BLOCK_ID);
    }

    @Test
    void retryRun_refusesNonFailedRuns() throws IOException {
        seedArticle();
        CheckRun done = saveRun(CheckRunStatus.DONE);
        CheckRun queued = saveRun(CheckRunStatus.QUEUED);

        assertThat(checkRunAdminService.retryRun(done.getId())).isEqualTo(CheckRunAdminOperationResult.RUN_NOT_FAILED);
        assertThat(checkRunAdminService.retryRun(queued.getId())).isEqualTo(CheckRunAdminOperationResult.RUN_NOT_FAILED);

        assertThat(dataManager.load(CheckRun.class).id(done.getId()).one().getStatus())
                .isEqualTo(CheckRunStatus.DONE);
        assertThat(dataManager.load(CheckRun.class).id(queued.getId()).one().getStatus())
                .isEqualTo(CheckRunStatus.QUEUED);
    }

    @Test
    void retryQueueJob_reschedulesUnpickedFailedRow() throws IOException {
        seedArticle();
        UUID runId = UUID.randomUUID();
        instancePrefix = runId + ":";
        String instanceId = runId + ":queue-retry";
        byte[] payload = jobPayloadCodec.encode(new CheckBlockJobPayload(runId, "queue-retry"));
        Instant future = Instant.now().plus(Duration.ofHours(2));
        applicationTaskEnqueue.scheduleOneTime(CheckBlockTaskNames.EXECUTE_BLOCK, instanceId, payload, future);
        Instant lastFailure = Instant.now().minus(Duration.ofMinutes(5));
        jdbcTemplate.update(
                "UPDATE scheduled_tasks SET consecutive_failures = ?, last_failure = ?, execution_time = ?"
                        + " WHERE task_name = ? AND task_instance = ?",
                2,
                Timestamp.from(lastFailure),
                Timestamp.from(future),
                CheckBlockTaskNames.EXECUTE_BLOCK,
                instanceId);

        assertThat(checkRunAdminService.retryQueueJob(CheckBlockTaskNames.EXECUTE_BLOCK, instanceId))
                .isEqualTo(CheckRunAdminOperationResult.SUCCESS);

        Timestamp executionTime = jdbcTemplate.queryForObject(
                "SELECT execution_time FROM scheduled_tasks WHERE task_name = ? AND task_instance = ?",
                Timestamp.class,
                CheckBlockTaskNames.EXECUTE_BLOCK,
                instanceId);
        Integer failures = jdbcTemplate.queryForObject(
                "SELECT consecutive_failures FROM scheduled_tasks WHERE task_name = ? AND task_instance = ?",
                Integer.class,
                CheckBlockTaskNames.EXECUTE_BLOCK,
                instanceId);
        assertThat(executionTime.toInstant()).isBefore(Instant.now().plus(Duration.ofMinutes(1)));
        assertThat(failures).isZero();
    }

    @Test
    void retryQueueJob_refusesPickedOrHealthyRows() throws IOException {
        seedArticle();
        UUID runId = UUID.randomUUID();
        instancePrefix = runId + ":";

        String pickedInstance = runId + ":picked";
        String healthyInstance = runId + ":healthy";
        byte[] payload = jobPayloadCodec.encode(new CheckBlockJobPayload(runId, "x"));
        applicationTaskEnqueue.scheduleOneTime(
                CheckBlockTaskNames.EXECUTE_BLOCK, pickedInstance, payload, Instant.now().plus(Duration.ofHours(1)));
        applicationTaskEnqueue.scheduleOneTime(
                CheckBlockTaskNames.EXECUTE_BLOCK, healthyInstance, payload, Instant.now().plus(Duration.ofHours(1)));

        jdbcTemplate.update(
                "UPDATE scheduled_tasks SET picked = TRUE, picked_by = ?, consecutive_failures = ?, last_failure = ?"
                        + " WHERE task_name = ? AND task_instance = ?",
                "worker-1",
                2,
                Timestamp.from(Instant.now()),
                CheckBlockTaskNames.EXECUTE_BLOCK,
                pickedInstance);

        assertThat(checkRunAdminService.retryQueueJob(CheckBlockTaskNames.EXECUTE_BLOCK, pickedInstance))
                .isEqualTo(CheckRunAdminOperationResult.QUEUE_JOB_PICKED);
        assertThat(checkRunAdminService.retryQueueJob(CheckBlockTaskNames.EXECUTE_BLOCK, healthyInstance))
                .isEqualTo(CheckRunAdminOperationResult.QUEUE_JOB_NOT_RETRYABLE);
    }

    private UUID seedFailedRunWithMixedBlocks() throws IOException {
        seedArticle();
        ObjectNode reportRoot =
                reportService.parseReport(reportService.newQueuedReport(List.of(FAILED_BLOCK_ID, OK_BLOCK_ID)));
        reportService.mergeBlockFailed(reportRoot, FAILED_BLOCK_ID, "boom", null);
        reportService.mergeBlockSuccess(reportRoot, OK_BLOCK_ID, List.of(), Map.of(), Map.of());

        CheckRun run = dataManager.create(CheckRun.class);
        run.setArticle(article);
        run.setOffice(office);
        run.setTextVersion(version);
        run.setCheckType(CheckType.STYLE);
        run.setScope(RunScope.FULL);
        run.setStatus(CheckRunStatus.FAILED);
        run.setError("run failed");
        run.setFinishedAt(OffsetDateTime.now());
        run.setReport(reportService.writeReport(reportRoot));
        return dataManager.save(run).getId();
    }

    private CheckRun saveRun(CheckRunStatus status) {
        CheckRun run = dataManager.create(CheckRun.class);
        run.setArticle(article);
        run.setOffice(office);
        run.setTextVersion(version);
        run.setCheckType(CheckType.STYLE);
        run.setScope(RunScope.FULL);
        run.setStatus(status);
        run.setReport(reportService.newQueuedReport(List.of(FAILED_BLOCK_ID)));
        return dataManager.save(run);
    }

    private void seedArticle() throws IOException {
        if (office != null) {
            return;
        }
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = dataManager.create(EditorialOffice.class);
        office.setName("Step714 admin office");
        office.setSlug("step714-admin-" + System.nanoTime());
        office = dataManager.save(office);

        membership = dataManager.create(Membership.class);
        membership.setUser(admin);
        membership.setOffice(office);
        membership.setRole(MembershipRole.AUTHOR);
        membership = dataManager.save(membership);

        article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Admin retry article");
        article.setAuthor(membership);
        article.setSource(ArticleSource.PASTE);
        article = dataManager.save(article);

        try (InputStream in = getClass().getResourceAsStream("/documents/document-example.json")) {
            String json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            NormalizedDocument normalized = documentProcessor.normalize(json);
            version = dataManager.create(TextVersion.class);
            version.setArticle(article);
            version.setOffice(office);
            version.setNumber(1);
            version.setDocument(normalized.json());
            version.setPlainText(normalized.plainText());
            version.setHash("f".repeat(64));
            version.setReason(VersionReason.MANUAL);
            version.setCommittedBy(membership);
            version = dataManager.save(version);
        }
    }

    private void removeFresh(Object entity) {
        if (!(entity instanceof BasicEntity basic) || basic.getId() == null) {
            return;
        }
        dataManager.load(entity.getClass()).id(basic.getId()).optional().ifPresent(loaded ->
                dataManager.save(new SaveContext()
                        .removing(loaded)
                        .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
    }
}
