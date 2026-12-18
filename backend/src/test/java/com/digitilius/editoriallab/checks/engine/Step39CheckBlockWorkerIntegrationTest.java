// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.engine;

import com.digitilius.editoriallab.checks.exception.CheckBlockException;
import com.digitilius.editoriallab.checks.exception.CheckBlockException;
import com.digitilius.editoriallab.checks.exception.QuotaExceededException;
import com.digitilius.editoriallab.checks.model.AnchorDraft;
import com.digitilius.editoriallab.checks.model.BlockResult;
import com.digitilius.editoriallab.checks.model.FindingDraft;
import com.digitilius.editoriallab.checks.queue.CheckBlockTaskNames;
import com.digitilius.editoriallab.checks.support.Step39CheckBlocksTestConfiguration;
import com.digitilius.editoriallab.checks.support.Step39ConfigurableCheckBlock;
import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.document.NormalizedDocument;
import com.digitilius.editoriallab.entity.Anchor;
import com.digitilius.editoriallab.entity.AnchorStatus;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.BasicEntity;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckRunStatus;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.EditorialMemory;
import com.digitilius.editoriallab.entity.MemoryDecision;
import com.digitilius.editoriallab.entity.MemoryScope;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Event;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingType;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.RunScope;
import com.digitilius.editoriallab.entity.Source;
import com.digitilius.editoriallab.entity.SourceKind;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.VersionReason;
import com.digitilius.editoriallab.entity.ClaimStatus;
import com.digitilius.editoriallab.checks.model.SourceRefDraft;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.security.UserRepository;
import io.jmix.data.PersistenceHints;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Import(Step39CheckBlocksTestConfiguration.class)
@TestPropertySource(
        properties = {
            "db-scheduler.enabled=true",
            "db-scheduler.polling-interval=PT1H",
            "db-scheduler.threads=1",
            "editorial-lab.checks.worker.transient-retry-delays[0]=PT0.1S",
            "editorial-lab.checks.worker.transient-retry-delays[1]=PT0.1S",
            "editorial-lab.checks.worker.transient-retry-delays[2]=PT0.1S"
        })
class Step39CheckBlockWorkerIntegrationTest {

    static final String BLOCK_ID = "b_p1a0000002";
    static final String BLOCK_TEXT = "В версии 3.7 появился KRaft.";

    @Autowired
    CheckBlockWorkerService workerService;

    @Autowired
    @Qualifier("step39OkBlock")
    Step39ConfigurableCheckBlock step39OkBlock;

    @Autowired
    @Qualifier("step39DocBlock")
    Step39ConfigurableCheckBlock step39DocBlock;

    @Autowired
    @Qualifier("step39FailBlock")
    Step39ConfigurableCheckBlock step39FailBlock;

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
    CheckRunReportService reportService;

    EditorialOffice office;
    Membership membership;
    Article article;
    TextVersion version;
    UUID runId;

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("DELETE FROM scheduled_tasks WHERE task_name = ?", CheckBlockTaskNames.EXECUTE_BLOCK);
        resetBlocks();
        if (office != null) {
            deleteFindingsForOffice();
            List<EditorialMemory> memories = dataManager.load(EditorialMemory.class)
                    .query("select m from editlab_EditorialMemory m where m.office.id = :officeId")
                    .parameter("officeId", office.getId())
                    .list();
            if (!memories.isEmpty()) {
                dataManager.save(new SaveContext()
                        .removing(memories)
                        .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
            }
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
        clearCurrentVersion(article);
        removeFresh(version);
        removeFresh(article);
        removeFresh(membership);
        removeFresh(office);
        office = null;
        runId = null;
    }

    @Test
    void happyPathPersistsFindingsAndCompletesRun() throws Exception {
        seedQueuedRun();
        step39OkBlock.setResultSupplier(() -> new BlockResult(List.of(validFinding("fp-ok")), null, null));

        workerService.executeBlock(runId, Step39CheckBlocksTestConfiguration.BLOCK_OK_ID, 0);
        runDocAndFailBlocks();

        CheckRun done = reloadRun();
        assertThat(done.getStatus()).isEqualTo(CheckRunStatus.DONE);
        List<Finding> findings = findingsForRun();
        assertThat(findings).hasSize(1);
        List<Anchor> anchors = anchorsForFinding(findings.getFirst().getId());
        assertThat(anchors).hasSize(1);
        assertThat(anchors.getFirst().getStatus()).isEqualTo(AnchorStatus.EXACT);
        assertThat(anchors.getFirst().getTextVersion().getId()).isEqualTo(version.getId());
        assertThat(eventTypes()).contains(EventType.RUN_STARTED, EventType.RUN_FINISHED);
    }

    @Test
    void droppedInvalidFindingIncrementsMetricOnly() throws Exception {
        seedQueuedRun();
        FindingDraft invalid = new FindingDraft(
                FindingType.STYLE,
                FindingSeverity.ADVISORY,
                "   ",
                "x",
                List.of(),
                null,
                false,
                "fp-drop",
                ClaimStatus.UNVERIFIED,
                null,
                List.of());
        step39OkBlock.setResultSupplier(() -> new BlockResult(List.of(invalid), null, null));

        workerService.executeBlock(runId, Step39CheckBlocksTestConfiguration.BLOCK_OK_ID, 0);
        runDocAndFailBlocks();

        JsonNode report = objectMapper.readTree(reloadRun().getReport());
        assertThat(report.path("blocks")
                        .path(Step39CheckBlocksTestConfiguration.BLOCK_OK_ID)
                        .path("metrics")
                        .path("droppedFindings")
                        .asInt())
                .isEqualTo(1);
        assertThat(findingsForRun()).isEmpty();
    }

    @Test
    void suppressedFingerprintSkipsFinding() throws Exception {
        seedQueuedRun();
        EditorialMemory memory = dataManager.create(EditorialMemory.class);
        memory.setOffice(office);
        memory.setFingerprint("fp-suppressed");
        memory.setCheckType(CheckType.RISKS);
        memory.setScope(MemoryScope.OFFICE);
        memory.setDecision(MemoryDecision.DO_NOT_SHOW);
        memory.setCreatedByMembership(membership);
        dataManager.save(memory);

        step39OkBlock.setResultSupplier(() -> new BlockResult(List.of(validFinding("fp-suppressed")), null, null));
        workerService.executeBlock(runId, Step39CheckBlocksTestConfiguration.BLOCK_OK_ID, 0);
        runDocAndFailBlocks();

        assertThat(findingsForRun()).isEmpty();
    }

    @Test
    void idempotencyReplacesPriorFindingIds() throws Exception {
        seedQueuedRun();
        AtomicReference<String> fingerprint = new AtomicReference<>("fp-v1");
        step39OkBlock.setResultSupplier(
                () -> new BlockResult(List.of(validFinding(fingerprint.get())), null, null));
        workerService.executeBlock(runId, Step39CheckBlocksTestConfiguration.BLOCK_OK_ID, 0);
        UUID firstId = findingIdsFromReport().getFirst();

        fingerprint.set("fp-v2");
        workerService.executeBlock(runId, Step39CheckBlocksTestConfiguration.BLOCK_OK_ID, 0);
        UUID secondId = findingIdsFromReport().getFirst();

        assertThat(firstId).isNotEqualTo(secondId);
        assertThat(dataManager.load(Finding.class).id(firstId).optional()).isEmpty();
        assertThat(findingsForRun()).hasSize(1);
        runDocAndFailBlocks();
    }

    @Test
    void idempotencyOnTwoBlockRun() throws Exception {
        seedQueuedRun();
        AtomicReference<String> fingerprint = new AtomicReference<>("fp-a1");
        step39OkBlock.setResultSupplier(
                () -> new BlockResult(List.of(validFinding(fingerprint.get())), null, null));
        step39DocBlock.setResultSupplier(() -> new BlockResult(List.of(), null, null));

        workerService.executeBlock(runId, Step39CheckBlocksTestConfiguration.BLOCK_OK_ID, 0);
        UUID firstId = findingIdsFromReport().getFirst();

        fingerprint.set("fp-a2");
        workerService.executeBlock(runId, Step39CheckBlocksTestConfiguration.BLOCK_OK_ID, 0);
        UUID secondId = findingIdsFromReport().getFirst();
        assertThat(dataManager.load(Finding.class).id(firstId).optional()).isEmpty();

        workerService.executeBlock(runId, Step39CheckBlocksTestConfiguration.BLOCK_DOC_ID, 0);
        workerService.executeBlock(runId, Step39CheckBlocksTestConfiguration.BLOCK_FAIL_ID, 0);
        assertThat(reloadRun().getStatus()).isEqualTo(CheckRunStatus.DONE);
        assertThat(secondId).isNotNull();
    }

    @Test
    void partialSuccessMarksDone() throws Exception {
        seedQueuedRun();
        step39OkBlock.setResultSupplier(() -> new BlockResult(List.of(validFinding("fp-partial")), null, null));
        step39FailBlock.setExceptionSupplier(() -> new CheckBlockException("block failed"));

        workerService.executeBlock(runId, Step39CheckBlocksTestConfiguration.BLOCK_OK_ID, 0);
        workerService.executeBlock(runId, Step39CheckBlocksTestConfiguration.BLOCK_DOC_ID, 0);
        workerService.executeBlock(runId, Step39CheckBlocksTestConfiguration.BLOCK_FAIL_ID, 0);

        CheckRun loaded = reloadRun();
        assertThat(loaded.getStatus()).isEqualTo(CheckRunStatus.DONE);
        JsonNode blocks = objectMapper.readTree(loaded.getReport()).path("blocks");
        assertThat(blocks.path(Step39CheckBlocksTestConfiguration.BLOCK_OK_ID).path("status").asString())
                .isEqualTo("ok");
        assertThat(blocks.path(Step39CheckBlocksTestConfiguration.BLOCK_FAIL_ID).path("status").asString())
                .isEqualTo("failed");
    }

    @Test
    void allBlocksFailMarksRunFailed() throws Exception {
        seedQueuedRun();
        CheckBlockException failure = new CheckBlockException("block failed");
        step39OkBlock.setExceptionSupplier(() -> failure);
        step39DocBlock.setExceptionSupplier(() -> failure);
        step39FailBlock.setExceptionSupplier(() -> failure);
        workerService.executeBlock(runId, Step39CheckBlocksTestConfiguration.BLOCK_OK_ID, 0);
        workerService.executeBlock(runId, Step39CheckBlocksTestConfiguration.BLOCK_DOC_ID, 0);
        workerService.executeBlock(runId, Step39CheckBlocksTestConfiguration.BLOCK_FAIL_ID, 0);
        CheckRun loaded = reloadRun();
        assertThat(loaded.getStatus()).isEqualTo(CheckRunStatus.FAILED);
        assertThat(eventTypes()).containsExactlyInAnyOrder(EventType.RUN_STARTED, EventType.RUN_FAILED);
    }

    @Test
    void quotaFailsRunImmediately() throws Exception {
        seedQueuedRun();
        step39OkBlock.setExceptionSupplier(() -> new QuotaExceededException("LLM quota exceeded for office"));
        workerService.executeBlock(runId, Step39CheckBlocksTestConfiguration.BLOCK_OK_ID, 0);
        CheckRun loaded = reloadRun();
        assertThat(loaded.getStatus()).isEqualTo(CheckRunStatus.FAILED);
        assertThat(loaded.getError()).containsIgnoringCase("quota");
        assertThat(eventTypes()).contains(EventType.RUN_FAILED);
        assertThat(eventTypes()).doesNotContain(EventType.RUN_FINISHED);
    }

    private FindingDraft validFinding(String fingerprint) {
        int start = BLOCK_TEXT.indexOf("3.7");
        return new FindingDraft(
                FindingType.STYLE,
                FindingSeverity.ADVISORY,
                "Title",
                "Explanation",
                List.of(new AnchorDraft.ByOffsets(BLOCK_ID, start, start + 3)),
                null,
                false,
                fingerprint,
                ClaimStatus.UNVERIFIED,
                null,
                List.of(new SourceRefDraft(SourceKind.WEB, "https://example.com", "Example", "snippet", null)));
    }

    private void seedQueuedRun() throws IOException {
        seedOfficeArticle();
        CheckRun created = dataManager.create(CheckRun.class);
        created.setArticle(article);
        created.setOffice(office);
        created.setTextVersion(version);
        created.setCheckType(CheckType.RISKS);
        created.setScope(RunScope.FULL);
        created.setStatus(CheckRunStatus.QUEUED);
        created.setReport(reportService.newQueuedReport(allRegisteredBlockIds()));
        runId = dataManager.save(created).getId();
    }

    private static List<String> allRegisteredBlockIds() {
        return List.of(
                Step39CheckBlocksTestConfiguration.BLOCK_OK_ID,
                Step39CheckBlocksTestConfiguration.BLOCK_DOC_ID,
                Step39CheckBlocksTestConfiguration.BLOCK_FAIL_ID);
    }

    private void runDocAndFailBlocks() {
        workerService.executeBlock(runId, Step39CheckBlocksTestConfiguration.BLOCK_DOC_ID, 0);
        workerService.executeBlock(runId, Step39CheckBlocksTestConfiguration.BLOCK_FAIL_ID, 0);
    }

    private void seedOfficeArticle() throws IOException {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = dataManager.create(EditorialOffice.class);
        office.setName("Step39 office");
        office.setSlug("step39-" + System.nanoTime());
        office = dataManager.save(office);

        membership = dataManager.create(Membership.class);
        membership.setUser(admin);
        membership.setOffice(office);
        membership.setRole(MembershipRole.AUTHOR);
        membership = dataManager.save(membership);

        article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Step39 article");
        article.setAuthor(membership);
        article.setSource(ArticleSource.PASTE);
        article.setWorkingDraftDirty(false);
        article = dataManager.save(article);

        String json = loadExampleDocument();
        NormalizedDocument normalized = documentProcessor.normalize(json);
        version = dataManager.create(TextVersion.class);
        version.setArticle(article);
        version.setOffice(office);
        version.setNumber(1);
        version.setDocument(normalized.json());
        version.setPlainText(normalized.plainText());
        version.setHash("d".repeat(64));
        version.setReason(VersionReason.MANUAL);
        version.setCommittedBy(membership);
        version = dataManager.save(version);

        Article loaded = dataManager.load(Article.class).id(article.getId()).one();
        loaded.setCurrentVersion(version);
        dataManager.save(loaded);
    }

    private List<UUID> findingIdsFromReport() throws IOException {
        JsonNode ids = objectMapper
                .readTree(reloadRun().getReport())
                .path("blocks")
                .path(Step39CheckBlocksTestConfiguration.BLOCK_OK_ID)
                .path("findingIds");
        return java.util.stream.StreamSupport.stream(ids.spliterator(), false)
                .map(n -> UUID.fromString(n.asString()))
                .toList();
    }

    private List<Finding> findingsForRun() {
        return dataManager.load(Finding.class)
                .query("select f from editlab_Finding f where f.run.id = :runId")
                .parameter("runId", runId)
                .list();
    }

    private List<Anchor> anchorsForFinding(UUID findingId) {
        return dataManager.load(Anchor.class)
                .query("select a from editlab_Anchor a where a.finding.id = :findingId")
                .parameter("findingId", findingId)
                .list();
    }

    private List<Source> sourcesForFinding(UUID findingId) {
        return dataManager.load(Source.class)
                .query("select s from editlab_Source s where s.finding.id = :findingId")
                .parameter("findingId", findingId)
                .list();
    }

    private Set<EventType> eventTypes() {
        return dataManager.load(Event.class)
                .query("select e from editlab_Event e where e.office.id = :officeId and e.targetId = :runId")
                .parameter("officeId", office.getId())
                .parameter("runId", runId)
                .list()
                .stream()
                .map(Event::getType)
                .collect(java.util.stream.Collectors.toSet());
    }

    private CheckRun reloadRun() {
        return dataManager.load(CheckRun.class).id(runId).one();
    }

    private void deleteFindingsForOffice() {
        List<Finding> findings = dataManager.load(Finding.class)
                .query("select f from editlab_Finding f where f.office.id = :officeId")
                .parameter("officeId", office.getId())
                .list();
        if (findings.isEmpty()) {
            return;
        }
        List<UUID> ids = findings.stream().map(Finding::getId).toList();
        List<Source> sources = dataManager.load(Source.class)
                .query("select s from editlab_Source s where s.finding.id in :ids")
                .parameter("ids", ids)
                .list();
        List<Anchor> anchors = dataManager.load(Anchor.class)
                .query("select a from editlab_Anchor a where a.finding.id in :ids")
                .parameter("ids", ids)
                .list();
        dataManager.save(new SaveContext()
                .removing(sources)
                .removing(anchors)
                .removing(findings)
                .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
    }

    private void resetBlocks() {
        step39OkBlock.resetInvocations();
        step39DocBlock.resetInvocations();
        step39FailBlock.resetInvocations();
        step39OkBlock.setExceptionSupplier(null);
        step39DocBlock.setExceptionSupplier(null);
        step39FailBlock.setExceptionSupplier(null);
        step39OkBlock.setResultSupplier(() -> new BlockResult(List.of(), null, null));
        step39DocBlock.setResultSupplier(() -> new BlockResult(List.of(), null, null));
        step39FailBlock.setResultSupplier(() -> new BlockResult(List.of(), null, null));
    }

    private void clearCurrentVersion(Article target) {
        if (target == null || target.getId() == null) {
            return;
        }
        dataManager.load(Article.class).id(target.getId()).optional().ifPresent(loaded -> {
            if (loaded.getCurrentVersion() != null) {
                loaded.setCurrentVersion(null);
                dataManager.save(loaded);
            }
        });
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

    private String loadExampleDocument() throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/documents/document-example.json")) {
            assertThat(in).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}