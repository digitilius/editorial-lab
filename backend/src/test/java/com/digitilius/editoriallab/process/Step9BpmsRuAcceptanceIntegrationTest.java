// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.api.generated.model.ActionRequest;
import com.digitilius.editoriallab.api.generated.model.GlossaryPanelAction;
import com.digitilius.editoriallab.checks.support.FakeLlmGateway;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticlePublication;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckRunStatus;
import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.DictionaryEntryStatus;
import com.digitilius.editoriallab.entity.Digest;
import com.digitilius.editoriallab.entity.DigestItem;
import com.digitilius.editoriallab.entity.DigestStatus;
import com.digitilius.editoriallab.entity.Event;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.entity.GlossaryDecision;
import com.digitilius.editoriallab.entity.TranslationMode;
import com.digitilius.editoriallab.entity.WorkAction;
import com.digitilius.editoriallab.entity.WorkActionStatus;
import com.digitilius.editoriallab.process.schedule.ScheduledOfficeProcessRunner;
import com.digitilius.editoriallab.process.schedule.ScheduledProcessClock;
import com.digitilius.editoriallab.process.worker.EngineExternalJobTestDriver;
import com.digitilius.editoriallab.process.worker.TranslationHandlerTestFakes;
import com.digitilius.editoriallab.api.generated.model.ReleaseGate;
import com.digitilius.editoriallab.publication.ReleaseGateService;
import com.digitilius.editoriallab.publication.PublicationTargetService;
import com.digitilius.editoriallab.security.EditorRole;
import com.digitilius.editoriallab.service.AgentIdentityService;
import com.digitilius.editoriallab.service.DictionaryEntryImportService;
import com.digitilius.editoriallab.sources.url.UrlFetchTestSupport;
import com.digitilius.editoriallab.sources.url.UrlSourceTextExtractor;
import com.digitilius.editoriallab.test_support.Await;
import com.digitilius.editoriallab.test_support.BpmsRuE2eTeardown;
import com.digitilius.editoriallab.test_support.BpmsRuOfficeProvisioner;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.jmix.core.FetchPlan;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/** Track 9.15: scheduled digest through parallel translations, glossary BPMN, release gate, and publication. */
@Timeout(300)
@TestPropertySource(
        properties = {
            "editorial.engine.worker.enabled=true",
            "editorial.engine.worker.poll-interval=PT1H"
        })
@Import({UrlFetchTestSupport.class, TranslationHandlerTestFakes.class, Step9BpmsRuAcceptanceIntegrationTest.ClockConfig.class})
class Step9BpmsRuAcceptanceIntegrationTest extends AbstractEngineIntegrationTest {

    private static final ZoneId MOSCOW = ZoneId.of("Europe/Moscow");
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @Autowired
    ScheduledOfficeProcessRunner scheduledRunner;

    @Autowired
    ClockConfig clockConfig;

    @Autowired
    DigestActionService digestActionService;

    @Autowired
    ArticleActionService articleActionService;

    @Autowired
    GlossaryEntryActionService glossaryEntryActionService;

    @Autowired
    ReleaseGateService releaseGateService;

    @Autowired
    DictionaryEntryImportService dictionaryImportService;

    @Autowired
    PublicationTargetService publicationTargetService;

    @Autowired
    AgentIdentityService agentIdentityService;

    @Autowired
    ProcessDeployer processDeployer;

    @Autowired
    FakeLlmGateway fakeLlmGateway;

    @Autowired
    ApplicationContext applicationContext;

    @MockitoBean
    UrlSourceTextExtractor urlSourceTextExtractor;

    private HttpServer feedServer;
    private HttpServer wpServer;
    private int feedPort;
    private int wpPort;
    private final AtomicInteger wpPosts = new AtomicInteger();

    BpmsRuOfficeProvisioner.Provisioned provisioned;

    @BeforeEach
    void provisionOffice() throws Exception {
        assignRole(editor, EditorRole.CODE, RoleAssignmentRoleType.RESOURCE);
        when(urlSourceTextExtractor.extract(anyString()))
                .thenReturn(new UrlSourceTextExtractor.Outcome("English source text.", "Source title", null));

        startStubServers();
        fakeLlmGateway.reset();
        clockConfig.clock.setInstant(Instant.parse("2024-01-08T09:00:00Z"));

        provisioned = BpmsRuOfficeProvisioner.provision(
                dataManager,
                dictionaryImportService,
                publicationTargetService,
                agentIdentityService,
                processDeployer,
                office,
                BpmsRuOfficeProvisioner.feedUrl(feedPort, "/feed"),
                "http://" + UrlFetchTestSupport.TEST_HOST + ":" + wpPort,
                toRemove);
    }

    @AfterEach
    void stopStubServersAndExtendedTeardown() {
        if (office != null && office.getId() != null) {
            BpmsRuE2eTeardown.deleteForOffice(dataManager, office.getId());
        }
        if (feedServer != null) {
            feedServer.stop(0);
            feedServer = null;
        }
        if (wpServer != null) {
            wpServer.stop(0);
            wpServer = null;
        }
    }

    @Test
    void scheduledDigestThroughPublicationAndGlossaryBpmn() throws Exception {
        scheduledRunner.runOnce();
        clockConfig.clock.setInstant(ZonedDateTime.of(2024, 1, 10, 10, 30, 0, 0, MOSCOW).toInstant());
        scheduledRunner.runOnce();

        Digest digest = systemAuthenticator.withSystem(() -> dataManager.load(Digest.class)
                .query("select d from editlab_Digest d where d.office.id = :officeId order by d.createdDate desc")
                .parameter("officeId", office.getId())
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE).add("office"))
                .list()
                .stream()
                .findFirst()
                .orElseThrow());
        toRemove.add(digest);
        assertThat(digest.getStatus()).isEqualTo(DigestStatus.COLLECTING);
        assertThat(digest.getScheduledSlot()).isNotNull();
        assertThat(digest.getProcessInstanceId()).isNotBlank();
        assertThat(engineClient.findProcessInstances(tenant(), digest.getId().toString())).isNotEmpty();

        fakeLlmGateway.enqueueSuccess(
                "digest.item_enrich",
                OBJECT_MAPPER.readTree("""
                        {"items":[
                          {"index":0,"summary":"Кратко 1","recommendation":"Да"},
                          {"index":1,"summary":"Кратко 2","recommendation":"Да"},
                          {"index":2,"summary":"Кратко 3","recommendation":"Нет"}
                        ]}"""));

        Await.until(
                () -> {
                    EngineExternalJobTestDriver.pollOnce(applicationContext);
                    return reloadDigest(digest.getId()).getStatus() == DigestStatus.SELECTION;
                },
                Duration.ofSeconds(90),
                Duration.ofMillis(300),
                "digest collect did not finish");
        taskProjection.reconcileProcessInstance(digest.getProcessInstanceId());

        List<DigestItem> items = itemsForDigest(digest.getId());
        assertThat(items).hasSizeGreaterThanOrEqualTo(3);
        items.stream().limit(2).forEach(item -> {
            item.setSelected(true);
            item.setTranslationMode(TranslationMode.FULL);
            dataManager.save(item);
        });

        digestActionService.completeSelection(digest.getId(), editor.getId());

        List<Article> articles = systemAuthenticator.withSystem(() -> dataManager.load(Article.class)
                .query("select a from editlab_Article a where a.office.id = :officeId")
                .parameter("officeId", office.getId())
                .list());
        assertThat(articles).hasSize(2);
        articles.forEach(a -> toRemove.add(a));
        assertThat(articles.stream().map(Article::getProcessInstanceId).distinct().count()).isEqualTo(2);

        Article articleA = articles.stream().min(Comparator.comparing(Article::getTitle)).orElseThrow();
        Article articleB = articles.stream().max(Comparator.comparing(Article::getTitle)).orElseThrow();

        fakeLlmGateway.enqueueSuccess(
                "translation.draft.full",
                OBJECT_MAPPER.readTree("{\"document\":{\"type\":\"doc\",\"attrs\":{\"schemaVersion\":1},\"content\":[{\"type\":\"paragraph\",\"attrs\":{\"blockId\":\"b_e2ea000001\"},\"content\":[{\"type\":\"text\",\"text\":\"Перевод A.\"}]}]},\"plainText\":\"Перевод A.\"}"));
        fakeLlmGateway.enqueueSuccess(
                "translation.draft.full",
                OBJECT_MAPPER.readTree("{\"document\":{\"type\":\"doc\",\"attrs\":{\"schemaVersion\":1},\"content\":[{\"type\":\"paragraph\",\"attrs\":{\"blockId\":\"b_e2eb000001\"},\"content\":[{\"type\":\"text\",\"text\":\"Перевод B.\"}]}]},\"plainText\":\"Перевод B.\"}"));
        fakeLlmGateway.enqueueSuccess(
                "translation.revise",
                OBJECT_MAPPER.readTree("{\"document\":{\"type\":\"doc\",\"attrs\":{\"schemaVersion\":1},\"content\":[{\"type\":\"paragraph\",\"attrs\":{\"blockId\":\"b_e2ea000001\"},\"content\":[{\"type\":\"text\",\"text\":\"Перевод A v2.\"}]}]},\"plainText\":\"Перевод A v2.\"}"));

        runTranslationToPublished(articleA, true);
        runTranslationToPublished(articleB, false);

        assertThat(wpPosts.get()).isGreaterThanOrEqualTo(2);
        articles = systemAuthenticator.withSystem(() -> dataManager.load(Article.class)
                .query("select a from editlab_Article a where a.office.id = :officeId")
                .parameter("officeId", office.getId())
                .list());
        for (Article article : articles) {
            assertThat(article.getState()).isEqualTo(ArticleState.PUBLISHED);
            assertThat(article.getPublishedUrl()).isNotBlank();
            List<Event> publishedEvents = dataManager.load(Event.class)
                    .query("select e from editlab_Event e where e.article.id = :id and e.type = :type")
                    .parameter("id", article.getId())
                    .parameter("type", EventType.PUBLISHED.getId())
                    .list();
            assertThat(publishedEvents).isNotEmpty();
            assertThat(engineClient.findProcessInstances(tenant(), article.getId().toString())).isEmpty();
        }

        DictionaryEntry pendingApprove = findGlossaryEntry("Event-driven");
        DictionaryEntry pendingReject = findGlossaryEntry("Low-code");
        approveGlossaryTerm(pendingApprove);
        rejectGlossaryTerm(pendingReject);
    }

    private void runTranslationToPublished(Article article, boolean withReturnLoop) {
        driveUntilDraft(article);
        driveWave1(article);

        assertThat(reload(article).getState()).isEqualTo(ArticleState.REVIEW);

        if (withReturnLoop) {
            articleActionService.perform(
                    article.getId(), editor.getId(), ArticleActionService.RETURN, "Tighten lead", null, false);
            Await.until(
                    () -> {
                        EngineExternalJobTestDriver.pollOnce(applicationContext);
                        Article reloaded = reload(article);
                        return reloaded.getCurrentVersion() != null
                                && reloaded.getCurrentVersion().getPlainText().contains("v2");
                    },
                    Duration.ofSeconds(60),
                    Duration.ofMillis(300),
                    "revision not applied for " + article.getId());
            taskProjection.reconcileArticle(article.getId());
            driveWave1(article);
        }

        articleActionService.perform(
                article.getId(), editor.getId(), ArticleActionService.APPROVE, null, null, false);
        assertThat(reload(article).getState()).isEqualTo(ArticleState.READY_TO_RELEASE);

        ReleaseGate gate = systemAuthenticator.withSystem(() -> releaseGateService.build(reload(article)));
        assertThat(gate.getChecklist()).isNotNull();
        assertThat(gate.getPreview()).isNotNull();

        savePublication(reload(article));

        articleActionService.perform(
                article.getId(), editor.getId(), ArticleActionService.APPROVE, null, null, false);
        taskProjection.reconcileArticle(article.getId());

        Await.until(
                () -> {
                    EngineExternalJobTestDriver.pollOnce(applicationContext);
                    taskProjection.reconcileArticle(article.getId());
                    return reload(article).getState() == ArticleState.PUBLISHED;
                },
                Duration.ofSeconds(90),
                Duration.ofMillis(300),
                "article not published " + article.getId());
        taskProjection.reconcileArticle(article.getId());
    }

    private void driveUntilDraft(Article article) {
        Await.until(
                () -> {
                    EngineExternalJobTestDriver.pollOnce(applicationContext);
                    Article reloaded = reload(article);
                    return reloaded.getState() == ArticleState.DRAFT && reloaded.getCurrentVersion() != null;
                },
                Duration.ofSeconds(60),
                Duration.ofMillis(300),
                "translation draft for " + article.getId());
        taskProjection.reconcileArticle(article.getId());
    }

    private void driveWave1(Article article) {
        Await.until(
                () -> {
                    EngineExternalJobTestDriver.pollOnce(applicationContext);
                    return dataManager.load(CheckRun.class)
                            .query("select r from editlab_CheckRun r where r.article.id = :articleId and r.wave = 1")
                            .parameter("articleId", article.getId())
                            .list()
                            .size() > 0;
                },
                Duration.ofSeconds(60),
                Duration.ofMillis(300),
                "wave 1 runs not enqueued for " + article.getId());
        markWaveRunsDone(article.getId(), 1);
        assertThat(engineClient.correlateMessage(
                tenant(),
                article.getId().toString(),
                TranslationCycleProcess.MESSAGE_RUNS_FINISHED,
                Map.of())).isEqualTo(MessageCorrelationResult.DELIVERED);
        taskProjection.reconcileArticle(article.getId());
    }

    private void markWaveRunsDone(UUID articleId, int wave) {
        List<CheckRun> runs = dataManager.load(CheckRun.class)
                .query("select r from editlab_CheckRun r where r.article.id = :articleId and r.wave = :wave")
                .parameter("articleId", articleId)
                .parameter("wave", wave)
                .list();
        for (CheckRun run : runs) {
            run.setStatus(CheckRunStatus.DONE);
            dataManager.save(run);
        }
    }

    private void savePublication(Article article) {
        ArticlePublication publication = dataManager.load(ArticlePublication.class)
                .query("select p from editlab_ArticlePublication p where p.article.id = :id")
                .parameter("id", article.getId())
                .optional()
                .orElseGet(() -> {
                    ArticlePublication created = dataManager.create(ArticlePublication.class);
                    created.setOffice(office);
                    created.setArticle(article);
                    return created;
                });
        publication.setAttribution("Редакция bpms.ru (синтетика)");
        publication.setEditorNote("E2E");
        publication.setAiDisclosure(true);
        publication.setCategoriesJson("[\"news\"]");
        dataManager.save(publication);
        toRemove.add(publication);
    }

    private void approveGlossaryTerm(DictionaryEntry entry) {
        Await.until(
                () -> !openGlossaryActions(entry.getId()).isEmpty(),
                Duration.ofSeconds(30),
                Duration.ofMillis(200),
                "glossary review action for " + entry.getTerm());
        ActionRequest request = new ActionRequest();
        request.setReason("Approved in E2E");
        glossaryEntryActionService.perform(entry.getId(), GlossaryPanelAction.APPROVE, request, editor.getId());

        Await.until(
                () -> {
                    EngineExternalJobTestDriver.pollOnce(applicationContext);
                    return reloadEntry(entry.getId()).getStatus() == DictionaryEntryStatus.APPROVED;
                },
                Duration.ofSeconds(60),
                Duration.ofMillis(300),
                "glossary entry not approved");

        List<GlossaryDecision> decisions = dataManager.load(GlossaryDecision.class)
                .query("select d from editlab_GlossaryDecision d where d.entry.id = :id")
                .parameter("id", entry.getId())
                .list();
        assertThat(decisions).hasSize(1);
        assertThat(decisions.getFirst().getDecision()).isEqualTo("approve");
        assertThat(engineClient.findProcessInstances(tenant(), entry.getId().toString())).isEmpty();
    }

    private void rejectGlossaryTerm(DictionaryEntry entry) {
        Await.until(
                () -> !openGlossaryActions(entry.getId()).isEmpty(),
                Duration.ofSeconds(30),
                Duration.ofMillis(200),
                "glossary review action for " + entry.getTerm());
        ActionRequest request = new ActionRequest();
        request.setComment("Not used in E2E");
        glossaryEntryActionService.perform(entry.getId(), GlossaryPanelAction.REJECT, request, editor.getId());
        assertThat(reloadEntry(entry.getId()).getStatus()).isEqualTo(DictionaryEntryStatus.ARCHIVED);
        List<GlossaryDecision> decisions = dataManager.load(GlossaryDecision.class)
                .query("select d from editlab_GlossaryDecision d where d.entry.id = :id")
                .parameter("id", entry.getId())
                .list();
        assertThat(decisions).hasSize(1);
        assertThat(decisions.getFirst().getDecision()).isEqualTo("reject");
    }

    private DictionaryEntry findGlossaryEntry(String term) {
        return dataManager.load(DictionaryEntry.class)
                .query("select e from editlab_DictionaryEntry e where e.office.id = :officeId and e.term = :term")
                .parameter("officeId", office.getId())
                .parameter("term", term)
                .one();
    }

    private DictionaryEntry reloadEntry(UUID entryId) {
        return dataManager.load(DictionaryEntry.class).id(entryId).one();
    }

    private Digest reloadDigest(UUID digestId) {
        return dataManager.load(Digest.class).id(digestId).one();
    }

    private List<DigestItem> itemsForDigest(UUID digestId) {
        return dataManager.load(DigestItem.class)
                .query("select i from editlab_DigestItem i where i.digest.id = :digestId")
                .parameter("digestId", digestId)
                .list();
    }

    private void startStubServers() throws IOException {
        wpPosts.set(0);
        feedServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        feedPort = feedServer.getAddress().getPort();
        feedServer.createContext("/feed", Step9BpmsRuAcceptanceIntegrationTest::threeItemFeed);
        feedServer.start();

        wpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        wpPort = wpServer.getAddress().getPort();
        wpServer.createContext("/wp-json/wp/v2/posts", exchange -> handleWpPosts(exchange, wpPort, wpPosts));
        wpServer.start();
    }

    private static void threeItemFeed(HttpExchange exchange) throws IOException {
        String xml = """
                <?xml version="1.0"?>
                <rss version="2.0"><channel>
                  <item><title>E2E 1</title><link>https://example.com/e2e-1</link>
                    <pubDate>Wed, 03 Jan 2024 12:00:00 GMT</pubDate><description>One</description></item>
                  <item><title>E2E 2</title><link>https://example.com/e2e-2</link>
                    <pubDate>Wed, 03 Jan 2024 12:00:00 GMT</pubDate><description>Two</description></item>
                  <item><title>E2E 3</title><link>https://example.com/e2e-3</link>
                    <pubDate>Wed, 03 Jan 2024 12:00:00 GMT</pubDate><description>Three</description></item>
                </channel></rss>""";
        byte[] bytes = xml.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/rss+xml; charset=utf-8");
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static void handleWpPosts(HttpExchange exchange, int wpPort, AtomicInteger postCalls) throws IOException {
        if (exchange.getRequestURI().getQuery() != null
                && exchange.getRequestURI().getQuery().contains("slug=")) {
            byte[] bytes = "[]".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
        } else {
            postCalls.incrementAndGet();
            String body = "{\"id\":99,\"link\":\"http://url-sources.test:" + wpPort + "/post/99\"}";
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(201, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
        exchange.close();
    }

    static final class MutableClock {
        private Instant instant;

        MutableClock(Instant start) {
            this.instant = start;
        }

        void setInstant(Instant value) {
            this.instant = value;
        }

        Instant instant() {
            return instant;
        }
    }

    @TestConfiguration
    static class ClockConfig {
        final MutableClock clock = new MutableClock(Instant.parse("2024-01-08T09:00:00Z"));

        @Bean
        ScheduledProcessClock scheduledProcessClock() {
            return clock::instant;
        }
    }

    private List<WorkAction> openGlossaryActions(UUID entryId) {
        return systemAuthenticator.withSystem(() -> dataManager.load(WorkAction.class)
                .query("select a from editlab_WorkAction a where a.subjectId = :id and a.status = :open")
                .parameter("id", entryId)
                .parameter("open", WorkActionStatus.OPEN.getId())
                .list());
    }
}