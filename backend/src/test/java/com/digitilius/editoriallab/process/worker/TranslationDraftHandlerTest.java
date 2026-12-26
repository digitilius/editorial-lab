// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

import com.digitilius.editoriallab.checks.support.FakeLlmGateway;
import com.digitilius.editoriallab.document.PastePlainTextConverter;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.AuthorKind;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.SourceDocument;
import com.digitilius.editoriallab.entity.SourceDocumentKind;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.TranslationMode;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.llm.LlmException;
import com.digitilius.editoriallab.llm.LlmResult;
import com.digitilius.editoriallab.llm.TransientLlmException;
import com.digitilius.editoriallab.process.TranslationCycleProcess;
import com.digitilius.editoriallab.process.EngineExternalJob;
import com.digitilius.editoriallab.sources.url.UrlSourceTextExtractor;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import io.jmix.core.DataManager;
import io.jmix.core.security.UserRepository;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@Import(TranslationHandlerTestFakes.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
    "main.datasource.url=jdbc:hsqldb:mem:translation_draft_handler_it;DB_CLOSE_DELAY=-1"
})
class TranslationDraftHandlerTest {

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
    FakeLlmGateway fakeLlmGateway;

    @MockitoBean
    UrlSourceTextExtractor urlSourceTextExtractor;

    ExternalJobHandler handler;

    EditorialOffice office;
    EditorialOffice otherOffice;
    Membership membership;

    @BeforeEach
    void setUp() {
        handler = handlerRegistry.require(TranslationCycleProcess.TOPIC_TRANSLATION_DRAFT);
        fakeLlmGateway.reset();

        User admin = (User) userRepository.loadUserByUsername("admin");
        office = dataManager.create(EditorialOffice.class);
        office.setName("Translation draft office");
        office.setSlug("translation-draft-" + System.nanoTime());
        office = dataManager.save(office);

        otherOffice = dataManager.create(EditorialOffice.class);
        otherOffice.setName("Other translation office");
        otherOffice.setSlug("translation-draft-other-" + System.nanoTime());
        otherOffice = dataManager.save(otherOffice);

        membership = dataManager.create(Membership.class);
        membership.setUser(admin);
        membership.setOffice(office);
        membership.setRole(MembershipRole.EDITOR);
        membership.setActive(true);
        membership = dataManager.save(membership);
    }

    @Test
    void draftCreatesAgentV1CachesOriginalAndSetsWorkingDraft() throws Exception {
        when(urlSourceTextExtractor.extract(anyString()))
                .thenReturn(new UrlSourceTextExtractor.Outcome(
                        "Original English body from example.com.", "Example page", null));
        fakeLlmGateway.enqueueSuccess(
                "translation.draft.full",
                draftPayload("Переведённый текст."),
                llmTemplate());

        Article article = newTranslationArticle("");
        handler.handle(context(article.getId(), office.getId(), "job-draft-1"));

        Article reloaded = reloadArticle(article.getId());
        assertThat(reloaded.getCurrentVersion()).isNotNull();
        assertThat(reloaded.getCurrentVersion().getNumber()).isEqualTo(1);
        assertThat(reloaded.getCurrentVersion().getAuthorKind()).isEqualTo(AuthorKind.AGENT);
        assertThat(reloaded.getWorkingDraft()).isEqualTo(reloaded.getCurrentVersion().getDocument());
        assertThat(reloaded.getWorkingDraftDirty()).isFalse();

        SourceDocument source = urlSource(article.getId());
        assertThat(source.getText()).contains("Original English body");
        verify(urlSourceTextExtractor, atLeastOnce()).extract(anyString());
        assertThat(fakeLlmGateway.recordedCalls()).hasSize(1);
    }

    @Test
    void retryDoesNotCallLlmAgainOrCreateSecondVersion() throws Exception {
        when(urlSourceTextExtractor.extract(anyString()))
                .thenReturn(new UrlSourceTextExtractor.Outcome("Cached text.", null, null));
        fakeLlmGateway.enqueueSuccess("translation.draft.full", draftPayload("V1."), llmTemplate());
        Article article = newTranslationArticle("");
        handler.handle(context(article.getId(), office.getId(), "job-draft-retry"));
        fakeLlmGateway.reset();

        handler.handle(context(article.getId(), office.getId(), "job-draft-retry-2"));

        assertThat(versionCount(article.getId())).isEqualTo(1);
        assertThat(fakeLlmGateway.recordedCalls()).isEmpty();
    }

    @Test
    void wrongOfficeAndMissingArticleArePermanent() {
        Article article = newTranslationArticle("Stored text.");
        assertThatThrownBy(() -> handler.handle(context(article.getId(), otherOffice.getId(), "job-bad-office")))
                .isInstanceOf(ExternalJobPermanentFailureException.class);

        UUID missing = UUID.randomUUID();
        assertThatThrownBy(() -> handler.handle(context(missing, office.getId(), "job-missing")))
                .isInstanceOf(ExternalJobPermanentFailureException.class);
        verify(urlSourceTextExtractor, never()).extract(anyString());
    }

    @Test
    void nonTranslationArticleIsPermanent() {
        Article article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Writer article");
        article.setState(ArticleState.DRAFT);
        article.setAuthor(membership);
        article.setCurrentAssignee(membership);
        UUID articleId = dataManager.save(article).getId();

        assertThatThrownBy(() -> handler.handle(context(articleId, office.getId(), "job-not-translation")))
                .isInstanceOf(ExternalJobPermanentFailureException.class);
    }

    @Test
    void transientLlmFailureIsRetryableAndLeavesNoVersion() throws Exception {
        Article article = newTranslationArticle("Already stored original.");
        fakeLlmGateway.enqueueFailure(
                "translation.draft.full", new TransientLlmException("transientFailure", "net down"));

        assertThatThrownBy(() -> handler.handle(context(article.getId(), office.getId(), "job-llm-fail")))
                .isInstanceOf(TransientLlmException.class);
        assertThat(versionCount(article.getId())).isZero();
    }

    private Article newTranslationArticle(String storedText) {
        String emptyDoc;
        try {
            emptyDoc = PastePlainTextConverter.emptyDocumentJson(OBJECT_MAPPER);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        Article article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Translation");
        article.setState(ArticleState.DRAFT);
        article.setAuthor(membership);
        article.setCurrentAssignee(membership);
        article.setTranslationMode(TranslationMode.FULL);
        article.setSourceLanguage("en");
        article.setWorkingDraft(emptyDoc);
        article.setDraftRevision(0);
        article.setWorkingDraftDirty(false);
        article = dataManager.save(article);

        SourceDocument source = dataManager.create(SourceDocument.class);
        source.setArticle(article);
        source.setOffice(office);
        source.setKind(SourceDocumentKind.URL);
        source.setUrl("https://example.com/article-one");
        source.setTitle("Example article");
        source.setText(storedText);
        source.setAddedBy(membership);
        source.setAddedAt(OffsetDateTime.now());
        dataManager.save(source);
        return article;
    }

    private SourceDocument urlSource(UUID articleId) {
        return dataManager.load(SourceDocument.class)
                .query("select s from editlab_SourceDocument s where s.article.id = :articleId and s.kind = :kind")
                .parameter("articleId", articleId)
                .parameter("kind", SourceDocumentKind.URL.getId())
                .one();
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
                TranslationCycleProcess.ELEMENT_ST_DRAFT,
                "pi-draft",
                "ex-draft",
                tenantOfficeId.toString(),
                3,
                List.of(new EngineExternalJob.RestVariable(
                        TranslationCycleProcess.VAR_ARTICLE_ID, "string", articleId.toString())));
        return new ExternalJobContextImpl(job, workerProperties);
    }

    private static JsonNode draftPayload(String paragraphText) throws Exception {
        String json = """
                {"document":{"type":"doc","attrs":{"schemaVersion":1},"content":[{
                  "type":"paragraph","attrs":{"blockId":"b_test000001"},
                  "content":[{"type":"text","text":"%s"}]
                }]}}
                """.formatted(paragraphText);
        return OBJECT_MAPPER.readTree(json);
    }

    private static LlmResult<JsonNode> llmTemplate() {
        return new LlmResult<>(null, null, UUID.randomUUID(), "translation-model", 1, 1, false, Duration.ZERO);
    }
}