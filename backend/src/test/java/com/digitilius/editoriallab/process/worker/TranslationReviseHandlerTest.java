// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

import com.digitilius.editoriallab.checks.support.FakeLlmGateway;
import com.digitilius.editoriallab.document.PastePlainTextConverter;
import com.digitilius.editoriallab.entity.Anchor;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.AuthorKind;
import com.digitilius.editoriallab.entity.Discussion;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.FindingStatus;
import com.digitilius.editoriallab.entity.FindingType;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.SourceDocument;
import com.digitilius.editoriallab.entity.SourceDocumentKind;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.TranslationMode;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.VersionReason;
import com.digitilius.editoriallab.process.TranslationCycleProcess;
import com.digitilius.editoriallab.process.EngineExternalJob;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import io.jmix.core.DataManager;
import io.jmix.core.security.UserRepository;
import com.digitilius.editoriallab.document.DocumentProcessor;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@Import(TranslationHandlerTestFakes.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
    "main.datasource.url=jdbc:hsqldb:mem:translation_revise_handler_it;DB_CLOSE_DELAY=-1"
})
class TranslationReviseHandlerTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @Autowired
    ExternalJobHandlerRegistry handlerRegistry;

    @Autowired
    EngineWorkerProperties workerProperties;

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    @Autowired
    DocumentProcessor documentProcessor;

    @Autowired
    FakeLlmGateway fakeLlmGateway;

    ExternalJobHandler handler;

    EditorialOffice office;
    Membership humanMembership;

    @BeforeEach
    void setUp() {
        handler = handlerRegistry.require(TranslationCycleProcess.TOPIC_TRANSLATION_REVISE);
        fakeLlmGateway.reset();

        User admin = (User) userRepository.loadUserByUsername("admin");
        office = dataManager.create(EditorialOffice.class);
        office.setName("Translation revise office");
        office.setSlug("translation-revise-" + System.nanoTime());
        office = dataManager.save(office);

        humanMembership = dataManager.create(Membership.class);
        humanMembership.setUser(admin);
        humanMembership.setOffice(office);
        humanMembership.setRole(MembershipRole.EDITOR);
        humanMembership.setActive(true);
        humanMembership = dataManager.save(humanMembership);
    }

    @Test
    void revisePassesFeedbackToLlmAndCreatesNextAgentVersion() throws Exception {
        SeededArticle seeded = seedArticleWithVersionOneAndFeedback();
        fakeLlmGateway.enqueueSuccess("translation.revise", draftPayload("Версия 2."), llmTemplate());

        handler.handle(context(seeded.article().getId(), office.getId(), "job-revise-1"));

        // v1 (agent draft) + handover v2 with the editor return comment, then the revision.
        assertThat(versionCount(seeded.article().getId())).isEqualTo(3);
        TextVersion current = reloadArticle(seeded.article().getId()).getCurrentVersion();
        assertThat(current.getNumber()).isEqualTo(3);
        assertThat(current.getAuthorKind()).isEqualTo(AuthorKind.AGENT);

        Map<String, Object> vars = fakeLlmGateway.recordedCalls().getFirst().request().vars();
        assertThat((String) vars.get("editorNote")).contains("Fix glossary term");
        assertThat((String) vars.get("findings")).contains(seeded.finding().getId().toString());
        assertThat((String) vars.get("discussions")).contains("Please clarify");
        assertThat((String) vars.get("translation")).contains("Перевод v1");
    }

    @Test
    void retryWithSameJobIdDoesNotCreateAnotherVersion() throws Exception {
        SeededArticle seeded = seedArticleWithVersionOneAndFeedback();
        fakeLlmGateway.enqueueSuccess("translation.revise", draftPayload("Версия 2."), llmTemplate());
        handler.handle(context(seeded.article().getId(), office.getId(), "job-revise-same"));
        fakeLlmGateway.reset();

        handler.handle(context(seeded.article().getId(), office.getId(), "job-revise-same"));

        assertThat(versionCount(seeded.article().getId())).isEqualTo(3);
        assertThat(fakeLlmGateway.recordedCalls()).isEmpty();
    }

    @Test
    void newJobIdCreatesNextVersion() throws Exception {
        SeededArticle seeded = seedArticleWithVersionOneAndFeedback();
        fakeLlmGateway.enqueueSuccess("translation.revise", draftPayload("V2"), llmTemplate());
        handler.handle(context(seeded.article().getId(), office.getId(), "job-loop-1"));
        fakeLlmGateway.enqueueSuccess("translation.revise", draftPayload("V3"), llmTemplate());

        handler.handle(context(seeded.article().getId(), office.getId(), "job-loop-2"));

        assertThat(versionCount(seeded.article().getId())).isEqualTo(4);
        assertThat(reloadArticle(seeded.article().getId()).getCurrentVersion().getNumber()).isEqualTo(4);
    }

    @Test
    void noCurrentVersionIsPermanent() throws Exception {
        Article article = newTranslationArticleWithoutVersion();
        assertThatThrownBy(() -> handler.handle(context(article.getId(), office.getId(), "job-no-version")))
                .isInstanceOf(ExternalJobPermanentFailureException.class);
    }

    private SeededArticle seedArticleWithVersionOneAndFeedback() throws Exception {
        Article article = newTranslationArticleWithoutVersion();
        String docJson = """
                {"type":"doc","attrs":{"schemaVersion":1},"content":[{
                  "type":"paragraph","attrs":{"blockId":"b_rev0000001"},
                  "content":[{"type":"text","text":"Перевод v1"}]
                }]}""";
        var normalized = documentProcessor.normalize(OBJECT_MAPPER.readTree(docJson));
        String canonical = documentProcessor.canonicalJson().canonicalize(normalized.document());

        TextVersion v1 = dataManager.create(TextVersion.class);
        v1.setArticle(article);
        v1.setOffice(office);
        v1.setNumber(1);
        v1.setDocument(canonical);
        v1.setPlainText(normalized.plainText());
        v1.setHash(documentProcessor.canonicalJson().sha256Hex(normalized.document()));
        v1.setReason(VersionReason.MANUAL);
        v1.setAuthorKind(AuthorKind.AGENT);
        v1.setCommittedBy(humanMembership);
        v1 = dataManager.save(v1);
        article.setWorkingDraft(canonical);
        article = dataManager.save(article);

        TextVersion handover = dataManager.create(TextVersion.class);
        handover.setArticle(article);
        handover.setOffice(office);
        handover.setNumber(2);
        handover.setDocument(canonical);
        handover.setPlainText(normalized.plainText());
        handover.setHash(v1.getHash());
        handover.setReason(VersionReason.HANDOVER);
        handover.setAuthorKind(AuthorKind.HUMAN);
        handover.setCommittedBy(humanMembership);
        handover.setComment("Fix glossary term");
        handover = dataManager.save(handover);
        article.setCurrentVersion(handover);
        article = dataManager.save(article);

        Finding finding = dataManager.create(Finding.class);
        finding.setArticle(article);
        finding.setOffice(office);
        finding.setType(FindingType.STYLE);
        finding.setStatus(FindingStatus.OPEN);
        finding.setSeverity(FindingSeverity.ADVISORY);
        finding.setTitle("Term");
        finding.setExplanation("Use glossary");
        finding = dataManager.save(finding);

        Anchor anchor = dataManager.create(Anchor.class);
        anchor.setFinding(finding);
        anchor.setTextVersion(v1);
        anchor.setOffice(office);
        anchor.setBlockId("b_rev0000001");
        anchor.setStartOffset(0);
        anchor.setEndOffset(8);
        anchor.setQuote("Перевод");
        dataManager.save(anchor);

        Discussion discussion = dataManager.create(Discussion.class);
        discussion.setArticle(article);
        discussion.setOffice(office);
        discussion.setFinding(finding);
        discussion.setAuthor(humanMembership);
        discussion.setText("Please clarify");
        discussion.setResolved(false);
        dataManager.save(discussion);

        SourceDocument source = dataManager.create(SourceDocument.class);
        source.setArticle(article);
        source.setOffice(office);
        source.setKind(SourceDocumentKind.URL);
        source.setUrl("https://example.com/original");
        source.setTitle("Original title");
        source.setText("Original body text.");
        source.setAddedBy(humanMembership);
        source.setAddedAt(OffsetDateTime.now());
        dataManager.save(source);

        return new SeededArticle(article, finding);
    }

    private Article newTranslationArticleWithoutVersion() throws Exception {
        String emptyDoc = PastePlainTextConverter.emptyDocumentJson(OBJECT_MAPPER);
        Article article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Translation revise");
        article.setState(ArticleState.DRAFT);
        article.setAuthor(humanMembership);
        article.setCurrentAssignee(humanMembership);
        article.setTranslationMode(TranslationMode.FULL);
        article.setWorkingDraft(emptyDoc);
        article.setDraftRevision(0);
        article.setWorkingDraftDirty(false);
        return dataManager.save(article);
    }

    private int versionCount(UUID articleId) {
        Long count = dataManager.loadValue(
                        "select count(tv) from editlab_TextVersion tv where tv.article.id = :articleId",
                        Long.class)
                .parameter("articleId", articleId)
                .one();
        return count == null ? 0 : count.intValue();
    }

    private Article reloadArticle(UUID articleId) {
        return dataManager.load(Article.class)
                .id(articleId)
                .fetchPlan(fp -> fp.add("currentVersion", io.jmix.core.FetchPlan.BASE))
                .one();
    }

    private ExternalJobContext context(UUID articleId, UUID tenantOfficeId, String jobId) {
        EngineExternalJob job = new EngineExternalJob(
                jobId,
                TranslationCycleProcess.ELEMENT_ST_REVISE,
                "pi-revise",
                "ex-revise",
                tenantOfficeId.toString(),
                3,
                List.of(new EngineExternalJob.RestVariable(
                        TranslationCycleProcess.VAR_ARTICLE_ID, "string", articleId.toString())));
        return new ExternalJobContextImpl(job, workerProperties);
    }

    private static JsonNode draftPayload(String paragraphText) throws Exception {
        String json = """
                {"document":{"type":"doc","attrs":{"schemaVersion":1},"content":[{
                  "type":"paragraph","attrs":{"blockId":"b_rev0000002"},
                  "content":[{"type":"text","text":"%s"}]
                }]}}
                """.formatted(paragraphText);
        return OBJECT_MAPPER.readTree(json);
    }

    private static com.digitilius.editoriallab.llm.LlmResult<JsonNode> llmTemplate() {
        return new com.digitilius.editoriallab.llm.LlmResult<>(
                null, null, UUID.randomUUID(), "translation-model", 1, 1, false, Duration.ZERO);
    }

    private record SeededArticle(Article article, Finding finding) {}
}