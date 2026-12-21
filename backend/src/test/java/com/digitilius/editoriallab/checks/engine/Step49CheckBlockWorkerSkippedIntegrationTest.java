// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.engine;

import static org.assertj.core.api.Assertions.assertThat;

import com.digitilius.editoriallab.checks.exception.BlockSkipException;
import com.digitilius.editoriallab.checks.exception.CheckBlockException;
import com.digitilius.editoriallab.checks.model.BlockResult;
import com.digitilius.editoriallab.checks.support.Step39ConfigurableCheckBlock;
import com.digitilius.editoriallab.checks.support.Step49CheckBlocksTestConfiguration;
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
import com.digitilius.editoriallab.entity.Purpose;
import com.digitilius.editoriallab.entity.RunScope;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.VersionReason;
import com.digitilius.editoriallab.llm.CallContext;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.security.UserRepository;
import io.jmix.data.PersistenceHints;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Import(Step49CheckBlocksTestConfiguration.class)
class Step49CheckBlockWorkerSkippedIntegrationTest {

    @Autowired
    CheckBlockWorkerService workerService;

    @Autowired
    @Qualifier("step49SkipPromptBlock")
    Step39ConfigurableCheckBlock skipPromptBlock;

    @Autowired
    @Qualifier("step49SkipInputBlock")
    Step39ConfigurableCheckBlock skipInputBlock;

    @Autowired
    @Qualifier("step49OkBlock")
    Step39ConfigurableCheckBlock okBlock;

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    @Autowired
    DocumentProcessor documentProcessor;

    @Autowired
    CheckRunReportService reportService;

    @Autowired
    ObjectMapper objectMapper;

    EditorialOffice office;
    Membership membership;
    Article article;
    TextVersion version;
    UUID runId;

    @BeforeEach
    void resetBlocks() {
        skipPromptBlock.resetInvocations();
        skipInputBlock.resetInvocations();
        okBlock.resetInvocations();
        skipInputBlock.setExceptionSupplier(null);
        okBlock.setExceptionSupplier(null);
        okBlock.setResultSupplier(() -> new BlockResult(List.of(), null, null));
    }

    @AfterEach
    void cleanup() {
        if (office != null) {
            TestEventCleanup.deleteForOffices(dataManager, List.of(office));
            dataManager.load(CheckRun.class)
                    .query("select r from editlab_CheckRun r where r.office.id = :officeId")
                    .parameter("officeId", office.getId())
                    .list()
                    .forEach(this::removeFresh);
            removeFresh(version);
            removeFresh(article);
            removeFresh(membership);
            removeFresh(office);
        }
        office = null;
        runId = null;
    }

    @Test
    void missingPromptSkipsWithoutInvokingBlock() throws Exception {
        seedRun();

        workerService.executeBlock(runId, Step49CheckBlocksTestConfiguration.BLOCK_SKIP_PROMPT_ID, 0);

        assertThat(skipPromptBlock.invocationCount()).isZero();
        assertBlockStatus(Step49CheckBlocksTestConfiguration.BLOCK_SKIP_PROMPT_ID, CheckRunReportService.SKIPPED_NO_PROMPT);
        assertThat(reloadRun().getStatus()).isEqualTo(CheckRunStatus.RUNNING);
    }

    @Test
    void blockSkipExceptionMarksSkippedNoInput() throws Exception {
        seedRun();
        skipInputBlock.setExceptionSupplier(
                () -> new BlockSkipException(BlockSkipException.SKIPPED_NO_INPUT, "no requirements"));

        workerService.executeBlock(runId, Step49CheckBlocksTestConfiguration.BLOCK_SKIP_INPUT_ID, 0);

        assertBlockStatus(Step49CheckBlocksTestConfiguration.BLOCK_SKIP_INPUT_ID, CheckRunReportService.SKIPPED_NO_INPUT);
    }

    @Test
    void allSkippedMarksDone() throws Exception {
        seedRun();
        skipInputBlock.setExceptionSupplier(
                () -> new BlockSkipException(BlockSkipException.SKIPPED_NO_INPUT, "no input"));
        okBlock.setExceptionSupplier(
                () -> new BlockSkipException(BlockSkipException.SKIPPED_NO_INPUT, "no input"));

        executeAllBlocks();

        assertThat(reloadRun().getStatus()).isEqualTo(CheckRunStatus.DONE);
    }

    @Test
    void failedPlusSkippedWithoutOkMarksFailed() throws Exception {
        seedRun();
        skipInputBlock.setExceptionSupplier(
                () -> new BlockSkipException(BlockSkipException.SKIPPED_NO_INPUT, "skip"));
        okBlock.setExceptionSupplier(() -> new CheckBlockException("fail"));

        executeAllBlocks();

        assertThat(reloadRun().getStatus()).isEqualTo(CheckRunStatus.FAILED);
    }

    @Test
    void okPlusSkippedMarksDone() throws Exception {
        seedRun();
        skipInputBlock.setExceptionSupplier(
                () -> new BlockSkipException(BlockSkipException.SKIPPED_NO_INPUT, "skip"));

        executeAllBlocks();

        assertBlockStatus(Step49CheckBlocksTestConfiguration.BLOCK_OK_ID, "ok");
        assertThat(reloadRun().getStatus()).isEqualTo(CheckRunStatus.DONE);
    }

    @Test
    void callContextReflectsRunInitiatorAndCorrelation() throws Exception {
        seedOfficeArticle();
        CheckRun run = dataManager.create(CheckRun.class);
        run.setArticle(article);
        run.setOffice(office);
        run.setTextVersion(version);
        run.setCheckType(CheckType.RISKS);
        run.setScope(RunScope.FULL);
        run.setInitiator(membership);
        run = dataManager.save(run);

        DefaultBlockContext withInitiator = DefaultBlockContext.forRun(
                run, okBlock.descriptor(), null, Clock.systemUTC(), () -> false);
        CallContext cc = withInitiator.callContext();
        assertThat(cc.officeId()).isEqualTo(office.getId());
        assertThat(cc.articleId()).isEqualTo(article.getId());
        assertThat(cc.runId()).isEqualTo(run.getId());
        assertThat(cc.blockId()).isEqualTo(Step49CheckBlocksTestConfiguration.BLOCK_OK_ID);
        assertThat(cc.membershipId()).isEqualTo(membership.getId());
        assertThat(cc.purpose()).isEqualTo(Purpose.CHECK);
        assertThat(cc.correlationId()).isEqualTo(run.getId() + ":" + Step49CheckBlocksTestConfiguration.BLOCK_OK_ID);

        run.setInitiator(null);
        run = dataManager.save(run);
        DefaultBlockContext withoutInitiator = DefaultBlockContext.forRun(
                run, okBlock.descriptor(), null, Clock.systemUTC(), () -> false);
        assertThat(withoutInitiator.callContext().membershipId()).isNull();
    }

    private void executeAllBlocks() {
        workerService.executeBlock(runId, Step49CheckBlocksTestConfiguration.BLOCK_SKIP_PROMPT_ID, 0);
        workerService.executeBlock(runId, Step49CheckBlocksTestConfiguration.BLOCK_SKIP_INPUT_ID, 0);
        workerService.executeBlock(runId, Step49CheckBlocksTestConfiguration.BLOCK_OK_ID, 0);
    }

    /** A RISKS run expects every registered RISKS block, so the report lists all three test blocks. */
    private void seedRun() throws IOException {
        List<String> blockIds = List.of(
                Step49CheckBlocksTestConfiguration.BLOCK_SKIP_PROMPT_ID, Step49CheckBlocksTestConfiguration.BLOCK_SKIP_INPUT_ID, Step49CheckBlocksTestConfiguration.BLOCK_OK_ID);
        seedOfficeArticle();
        CheckRun created = dataManager.create(CheckRun.class);
        created.setArticle(article);
        created.setOffice(office);
        created.setTextVersion(version);
        created.setCheckType(CheckType.RISKS);
        created.setScope(RunScope.FULL);
        created.setStatus(CheckRunStatus.QUEUED);
        created.setReport(reportService.newQueuedReport(blockIds));
        runId = dataManager.save(created).getId();
    }

    private void seedOfficeArticle() throws IOException {
        if (office != null) {
            return;
        }
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = dataManager.create(EditorialOffice.class);
        office.setName("Step49 office");
        office.setSlug("step49-" + System.nanoTime());
        office = dataManager.save(office);

        membership = dataManager.create(Membership.class);
        membership.setUser(admin);
        membership.setOffice(office);
        membership.setRole(MembershipRole.AUTHOR);
        membership = dataManager.save(membership);

        article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Step49 article");
        article.setAuthor(membership);
        article.setSource(ArticleSource.PASTE);
        article = dataManager.save(article);

        NormalizedDocument normalized = documentProcessor.normalize(loadExampleDocument());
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
    }

    private void assertBlockStatus(String blockId, String status) throws IOException {
        var blocks = objectMapper.readTree(reloadRun().getReport()).path("blocks");
        assertThat(blocks.path(blockId).path("status").asString()).isEqualTo(status);
    }

    private CheckRun reloadRun() {
        return dataManager.load(CheckRun.class).id(runId).one();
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