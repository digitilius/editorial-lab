// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.checks.exception.CheckBlockException;
import com.digitilius.editoriallab.checks.model.BlockDescriptor;
import com.digitilius.editoriallab.checks.model.BlockEngine;
import com.digitilius.editoriallab.checks.model.BlockResult;
import com.digitilius.editoriallab.checks.model.BlockScope;
import com.digitilius.editoriallab.checks.model.CheckInput;
import com.digitilius.editoriallab.checks.queue.CheckBlockTaskNames;
import com.digitilius.editoriallab.checks.spi.BlockContext;
import com.digitilius.editoriallab.checks.spi.CheckBlock;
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
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.security.UserRepository;
import io.jmix.data.PersistenceHints;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Import(Step38CheckRunServiceTest.StubCheckBlocksConfiguration.class)
@TestPropertySource(
        properties = {
            "db-scheduler.enabled=true",
            "db-scheduler.polling-interval=PT1H",
            "db-scheduler.threads=1"
        })
public class Step38CheckRunServiceTest {

    static final String BLOCK_STUB_ID = "step38.style.block";
    static final String DOCUMENT_STUB_ID = "step38.style.document";
    static final String REQUIREMENTS_DOCUMENT_STUB_ID = "step38.requirements.document";
    static final String STYLE_REPEATS_ID = "style.repeats";
    static final String STYLE_LONG_SENTENCES_ID = "style.long-sentences";
    static final String TYPOGRAPHY_BLOCK_STUB_ID = "step38.typography.block";

    @Autowired
    CheckRunService checkRunService;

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

    EditorialOffice office;
    Membership membership;
    Article article;
    TextVersion version1;
    TextVersion version2;

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("DELETE FROM scheduled_tasks WHERE task_name = ?", CheckBlockTaskNames.EXECUTE_BLOCK);
        clearCurrentVersion(article);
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
        }
        if (office != null) {
            TestEventCleanup.deleteForOffices(dataManager, List.of(office));
        }
        removeFresh(version2);
        removeFresh(version1);
        removeFresh(article);
        removeFresh(membership);
        removeFresh(office);
        office = null;
    }

    @Test
    void happyPathEnqueuesJobsPerRegisteredBlock() throws Exception {
        seedArticleWithSingleVersion();

        List<CheckRun> runs = checkRunService.enqueue(
                article.getId(), List.of(CheckType.STYLE), RunScope.FULL, true, membership.getId());

        assertThat(runs).hasSize(1);
        CheckRun run = runs.getFirst();
        assertThat(run.getWave()).isNull();
        assertThat(run.getStatus()).isEqualTo(CheckRunStatus.QUEUED);

        List<String> instances = scheduledInstances();
        assertThat(instances).containsExactlyInAnyOrder(
                run.getId() + ":" + BLOCK_STUB_ID,
                run.getId() + ":" + DOCUMENT_STUB_ID,
                run.getId() + ":" + STYLE_REPEATS_ID,
                run.getId() + ":" + STYLE_LONG_SENTENCES_ID);
    }

    @Test
    void fullScopePersistsFullWithNullBlockIds() throws Exception {
        seedArticleWithSingleVersion();

        List<CheckRun> runs = checkRunService.enqueue(
                article.getId(), List.of(CheckType.STYLE), RunScope.FULL, false);

        CheckRun run = reload(runs.getFirst());
        assertThat(run.getScope()).isEqualTo(RunScope.FULL);
        assertThat(run.getBlockIds()).isNull();
        assertThat(scheduledInstances()).hasSize(4);
    }

    @Test
    void defaultScopeWithoutPriorDoneUsesFull() throws Exception {
        seedArticleWithSingleVersion();

        List<CheckRun> runs =
                checkRunService.enqueue(article.getId(), List.of(CheckType.STYLE), null, false);

        CheckRun run = reload(runs.getFirst());
        assertThat(run.getScope()).isEqualTo(RunScope.FULL);
        assertThat(scheduledInstances()).hasSize(4);
    }

    @Test
    void changedBlocksAfterPriorDoneSchedulesSubset() throws Exception {
        seedArticleWithTwoVersions();
        saveDoneRun(version1, CheckType.STYLE);

        List<CheckRun> runs = checkRunService.enqueue(
                article.getId(), List.of(CheckType.STYLE), RunScope.CHANGED_BLOCKS, false);

        CheckRun run = reload(runs.getFirst());
        assertThat(run.getScope()).isEqualTo(RunScope.CHANGED_BLOCKS);
        assertThat(run.getBlockIds()).isEqualTo("[\"b_p1a0000005\"]");

        List<String> instances = scheduledInstances();
        assertThat(instances)
                .contains(run.getId() + ":" + BLOCK_STUB_ID)
                .contains(run.getId() + ":" + DOCUMENT_STUB_ID)
                .contains(run.getId() + ":" + STYLE_REPEATS_ID)
                .contains(run.getId() + ":" + STYLE_LONG_SENTENCES_ID)
                .hasSize(4);
    }

    @Test
    void reenqueueOnSameVersionWithNoChangesCompletesImmediately() throws Exception {
        seedArticleWithSingleVersion();
        saveDoneRun(version1, CheckType.TYPOGRAPHY);

        List<CheckRun> runs = checkRunService.enqueue(
                article.getId(), List.of(CheckType.TYPOGRAPHY), RunScope.CHANGED_BLOCKS, false);

        CheckRun run = reload(runs.getFirst());
        assertThat(run.getStatus()).isEqualTo(CheckRunStatus.DONE);
        assertThat(run.getBlockIds()).isEqualTo("[]");
        assertThat(run.getReport()).isEqualTo("{}");
        assertThat(run.getStartedAt()).isNotNull();
        assertThat(run.getFinishedAt()).isNotNull();
        assertThat(scheduledInstances()).isEmpty();
    }

    @Test
    void documentOnlyTypeStoresFullEvenForChangedBlocksRequest() throws Exception {
        seedArticleWithSingleVersion();

        List<CheckRun> runs = checkRunService.enqueue(
                article.getId(), List.of(CheckType.REQUIREMENTS), RunScope.CHANGED_BLOCKS, false);

        CheckRun run = reload(runs.getFirst());
        assertThat(run.getScope()).isEqualTo(RunScope.FULL);
        assertThat(scheduledInstances()).containsExactly(run.getId() + ":" + REQUIREMENTS_DOCUMENT_STUB_ID);
    }

    @Test
    void dirtyDraftRejectsEnqueue() throws Exception {
        seedArticleWithSingleVersion();
        Article loaded = dataManager.load(Article.class).id(article.getId()).one();
        loaded.setWorkingDraftDirty(true);
        dataManager.save(loaded);

        assertThatThrownBy(() -> checkRunService.enqueue(
                        article.getId(), List.of(CheckType.STYLE), RunScope.FULL, false))
                .isInstanceOf(DraftConflictException.class)
                .extracting(e -> ((DraftConflictException) e).getReason())
                .isEqualTo(DraftConflictException.Reason.DRAFT_DIRTY);

        assertThat(countRuns()).isZero();
    }

    @Test
    void missingCurrentVersionRejectsEnqueue() throws Exception {
        seedArticleWithSingleVersion();
        clearCurrentVersion(article);

        assertThatThrownBy(() -> checkRunService.enqueue(
                        article.getId(), List.of(CheckType.STYLE), RunScope.FULL, false))
                .isInstanceOf(ArticleHasNoCommittedVersionException.class);
    }

    @Test
    void emptyTypesRejected() throws Exception {
        seedArticleWithSingleVersion();

        assertThatThrownBy(() -> checkRunService.enqueue(article.getId(), List.of(), RunScope.FULL, false))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void unknownArticleRejected() {
        assertThatThrownBy(() -> checkRunService.enqueue(
                        UUID.randomUUID(), List.of(CheckType.STYLE), RunScope.FULL, false))
                .isInstanceOf(ArticleNotFoundException.class);
    }

    @Test
    void zeroRegisteredBlocksCompletesImmediately() throws Exception {
        seedArticleWithSingleVersion();

        List<CheckRun> runs =
                checkRunService.enqueue(article.getId(), List.of(CheckType.FACTS), RunScope.FULL, false);

        CheckRun run = reload(runs.getFirst());
        assertThat(run.getStatus()).isEqualTo(CheckRunStatus.DONE);
        assertThat(scheduledInstances()).isEmpty();
    }

    @Test
    void jobsExistAfterServiceReturns() throws Exception {
        seedArticleWithSingleVersion();

        List<CheckRun> runs = checkRunService.enqueue(
                article.getId(), List.of(CheckType.STYLE), RunScope.FULL, false);

        assertThat(scheduledInstances()).hasSize(4);
        assertThat(reload(runs.getFirst()).getStatus()).isEqualTo(CheckRunStatus.QUEUED);
    }

    private void seedArticleWithSingleVersion() throws Exception {
        seedOfficeAndMembership();
        article = newArticle();
        version1 = saveVersion(article, 1, loadExampleDocument());
        linkCurrentVersion(version1);
    }

    private void seedArticleWithTwoVersions() throws Exception {
        seedOfficeAndMembership();
        article = newArticle();
        version1 = saveVersion(article, 1, loadExampleDocument());
        String changed = withNestedParagraphText(loadExampleDocument(), "изменённый текст");
        version2 = saveVersion(article, 2, changed);
        linkCurrentVersion(version2);
    }

    private void seedOfficeAndMembership() {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = dataManager.create(EditorialOffice.class);
        office.setName("Step38 office");
        office.setSlug("step38-" + System.nanoTime());
        office = dataManager.save(office);

        membership = dataManager.create(Membership.class);
        membership.setUser(admin);
        membership.setOffice(office);
        membership.setRole(MembershipRole.AUTHOR);
        membership = dataManager.save(membership);
    }

    private Article newArticle() {
        Article created = dataManager.create(Article.class);
        created.setOffice(office);
        created.setTitle("Step38 article");
        created.setAuthor(membership);
        created.setSource(ArticleSource.PASTE);
        created.setWorkingDraftDirty(false);
        return dataManager.save(created);
    }

    private TextVersion saveVersion(Article target, int number, String documentJson) throws IOException {
        NormalizedDocument normalized = documentProcessor.normalize(documentJson);
        TextVersion version = dataManager.create(TextVersion.class);
        version.setArticle(target);
        version.setOffice(office);
        version.setNumber(number);
        version.setDocument(normalized.json());
        version.setPlainText(normalized.plainText());
        version.setHash("c".repeat(64));
        version.setReason(VersionReason.MANUAL);
        version.setCommittedBy(membership);
        return dataManager.save(version);
    }

    private void linkCurrentVersion(TextVersion version) {
        Article loaded = dataManager.load(Article.class).id(article.getId()).one();
        loaded.setCurrentVersion(version);
        dataManager.save(loaded);
    }

    private void saveDoneRun(TextVersion textVersion, CheckType checkType) {
        CheckRun prior = dataManager.create(CheckRun.class);
        prior.setArticle(article);
        prior.setOffice(office);
        prior.setTextVersion(textVersion);
        prior.setCheckType(checkType);
        prior.setScope(RunScope.FULL);
        prior.setStatus(CheckRunStatus.DONE);
        prior.setReport("{}");
        prior.setFinishedAt(java.time.OffsetDateTime.parse("2026-01-01T00:00:00+00:00"));
        dataManager.save(prior);
    }

    private CheckRun reload(CheckRun run) {
        return dataManager.load(CheckRun.class).id(run.getId()).one();
    }

    private long countRuns() {
        return dataManager.loadValue(
                        "select count(r) from editlab_CheckRun r where r.article.id = :articleId", Long.class)
                .parameter("articleId", article.getId())
                .one();
    }

    private List<String> scheduledInstances() {
        return jdbcTemplate.queryForList(
                "SELECT task_instance FROM scheduled_tasks WHERE task_name = ?",
                String.class,
                CheckBlockTaskNames.EXECUTE_BLOCK);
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

    private String withNestedParagraphText(String json, String newText) throws IOException {
        JsonNode root = objectMapper.readTree(json);
        ArrayNode content = (ArrayNode) root.get("content");
        for (JsonNode node : content) {
            if ("bulletList".equals(node.get("type").asString())) {
                JsonNode paragraph = node.path("content").get(0).path("content").get(0);
                ((ArrayNode) paragraph.get("content")).removeAll();
                ((ArrayNode) paragraph.get("content"))
                        .add(objectMapper.createObjectNode().put("type", "text").put("text", newText));
            }
        }
        return objectMapper.writeValueAsString(root);
    }

    private String loadExampleDocument() throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/documents/document-example.json")) {
            assertThat(in).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @TestConfiguration
    public static class StubCheckBlocksConfiguration {

        @Bean
        CheckBlock step38StyleBlockStub() {
            return stub(BLOCK_STUB_ID, CheckType.STYLE, BlockScope.BLOCK);
        }

        @Bean
        CheckBlock step38StyleDocumentStub() {
            return stub(DOCUMENT_STUB_ID, CheckType.STYLE, BlockScope.DOCUMENT);
        }

        @Bean
        CheckBlock step38RequirementsDocumentStub() {
            return stub(REQUIREMENTS_DOCUMENT_STUB_ID, CheckType.REQUIREMENTS, BlockScope.DOCUMENT);
        }

        @Bean
        CheckBlock step38TypographyBlockStub() {
            return stub(TYPOGRAPHY_BLOCK_STUB_ID, CheckType.TYPOGRAPHY, BlockScope.BLOCK);
        }

        private static CheckBlock stub(String id, CheckType checkType, BlockScope scope) {
            return new CheckBlock() {
                @Override
                public BlockDescriptor descriptor() {
                    return new BlockDescriptor(
                            id,
                            checkType,
                            BlockEngine.DETERMINISTIC,
                            scope,
                            1,
                            Set.of(),
                            Duration.ofSeconds(30),
                            false);
                }

                @Override
                public BlockResult run(CheckInput input, BlockContext ctx) throws CheckBlockException {
                    return new BlockResult(List.of(), null, null);
                }
            };
        }
    }
}