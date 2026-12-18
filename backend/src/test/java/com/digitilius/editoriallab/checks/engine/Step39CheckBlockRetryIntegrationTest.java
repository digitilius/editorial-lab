// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.engine;

import com.digitilius.editoriallab.checks.exception.InvalidOutputException;
import com.digitilius.editoriallab.checks.exception.RetryableCheckBlockException;
import com.digitilius.editoriallab.checks.exception.TransientCheckException;
import com.digitilius.editoriallab.checks.queue.CheckBlockJobPayload;
import com.digitilius.editoriallab.checks.queue.CheckBlockJobPayloadCodec;
import com.digitilius.editoriallab.checks.queue.CheckBlockTaskNames;
import com.digitilius.editoriallab.checks.support.Step39CheckBlocksTestConfiguration;
import com.digitilius.editoriallab.checks.support.Step39ConfigurableCheckBlock;
import com.digitilius.editoriallab.checks.support.Step39TransientRetryTestConfiguration;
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
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Import(Step39TransientRetryTestConfiguration.class)
@TestPropertySource(
        properties = {
            "db-scheduler.enabled=true",
            "db-scheduler.polling-interval=PT0.2S",
            "db-scheduler.threads=1",
            "editorial-lab.checks.worker.transient-retry-delays[0]=PT0.1S",
            "editorial-lab.checks.worker.transient-retry-delays[1]=PT0.1S",
            "editorial-lab.checks.worker.transient-retry-delays[2]=PT0.1S"
        })
class Step39CheckBlockRetryIntegrationTest {

    @Autowired
    CheckBlockWorkerService workerService;

    @Autowired
    @Qualifier("step39TransientBlock")
    Step39ConfigurableCheckBlock step39TransientBlock;

    @Autowired
    @Qualifier("step39InvalidBlock")
    Step39ConfigurableCheckBlock step39InvalidBlock;

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    @Autowired
    DocumentProcessor documentProcessor;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    ApplicationTaskEnqueue applicationTaskEnqueue;

    @Autowired
    CheckBlockJobPayloadCodec jobPayloadCodec;

    @Autowired
    CheckRunReportService reportService;

    EditorialOffice office;
    Membership membership;
    Article article;
    TextVersion version;
    UUID runId;

    @AfterEach
    void cleanup() throws IOException {
        jdbcTemplate.update("DELETE FROM scheduled_tasks WHERE task_name = ?", CheckBlockTaskNames.EXECUTE_BLOCK);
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
        step39TransientBlock.resetInvocations();
        step39InvalidBlock.resetInvocations();
        office = null;
    }

    @Test
    void transientWorkerRetryThenFailsAfterCap() throws Exception {
        seedQueuedRun(Step39CheckBlocksTestConfiguration.BLOCK_TRANSIENT_ID);
        step39TransientBlock.setExceptionSupplier(() -> new TransientCheckException("down"));
        for (int cf = 0; cf < 3; cf++) {
            int attempt = cf;
            assertThatThrownBy(() -> workerService.executeBlock(
                            runId, Step39CheckBlocksTestConfiguration.BLOCK_TRANSIENT_ID, attempt))
                    .isInstanceOf(RetryableCheckBlockException.class);
        }
        workerService.executeBlock(runId, Step39CheckBlocksTestConfiguration.BLOCK_TRANSIENT_ID, 3);
        assertThat(step39TransientBlock.invocationCount()).isEqualTo(4);
    }

    @Test
    void invalidOutputRetriesOnce() throws Exception {
        seedQueuedRun(Step39CheckBlocksTestConfiguration.BLOCK_INVALID_ID);
        step39InvalidBlock.setExceptionSupplier(() -> new InvalidOutputException("schema"));
        assertThatThrownBy(() -> workerService.executeBlock(
                        runId, Step39CheckBlocksTestConfiguration.BLOCK_INVALID_ID, 0))
                .isInstanceOf(RetryableCheckBlockException.class);
        workerService.executeBlock(runId, Step39CheckBlocksTestConfiguration.BLOCK_INVALID_ID, 1);
        assertThat(step39InvalidBlock.invocationCount()).isEqualTo(2);
    }

    @Test
    void schedulerRetriesTransientFourTimes() throws Exception {
        seedQueuedRun(Step39CheckBlocksTestConfiguration.BLOCK_TRANSIENT_ID);
        step39TransientBlock.setExceptionSupplier(() -> new TransientCheckException("down"));
        step39TransientBlock.resetInvocations();

        String instanceId = runId + ":" + Step39CheckBlocksTestConfiguration.BLOCK_TRANSIENT_ID;
        byte[] payload = jobPayloadCodec.encode(new CheckBlockJobPayload(
                runId, Step39CheckBlocksTestConfiguration.BLOCK_TRANSIENT_ID));
        applicationTaskEnqueue.scheduleOneTime(CheckBlockTaskNames.EXECUTE_BLOCK, instanceId, payload, Instant.now());

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (System.nanoTime() < deadline && step39TransientBlock.invocationCount() < 4) {
            Thread.sleep(100);
        }
        assertThat(step39TransientBlock.invocationCount()).isEqualTo(4);
    }

    private void seedQueuedRun(String blockId) throws IOException {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = dataManager.create(EditorialOffice.class);
        office.setName("Step39 retry office");
        office.setSlug("step39-retry-" + System.nanoTime());
        office = dataManager.save(office);

        membership = dataManager.create(Membership.class);
        membership.setUser(admin);
        membership.setOffice(office);
        membership.setRole(MembershipRole.AUTHOR);
        membership = dataManager.save(membership);

        article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Retry article");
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
            version.setHash("e".repeat(64));
            version.setReason(VersionReason.MANUAL);
            version.setCommittedBy(membership);
            version = dataManager.save(version);
        }

        CheckRun created = dataManager.create(CheckRun.class);
        created.setArticle(article);
        created.setOffice(office);
        created.setTextVersion(version);
        created.setCheckType(CheckType.RISKS);
        created.setScope(RunScope.FULL);
        created.setStatus(CheckRunStatus.QUEUED);
        created.setReport(reportService.newQueuedReport(List.of(blockId)));
        runId = dataManager.save(created).getId();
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