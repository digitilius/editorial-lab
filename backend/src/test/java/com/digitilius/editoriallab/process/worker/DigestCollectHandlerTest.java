// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

import com.digitilius.editoriallab.checks.support.FakeLlmGateway;
import com.digitilius.editoriallab.entity.Digest;
import com.digitilius.editoriallab.entity.DigestItem;
import com.digitilius.editoriallab.entity.DigestStatus;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EditorialOfficeStatus;
import com.digitilius.editoriallab.entity.OfficeFeedSource;
import com.digitilius.editoriallab.entity.OfficeFeedSourceKind;
import com.digitilius.editoriallab.llm.LlmException;
import com.digitilius.editoriallab.process.DigestCycleProcess;
import com.digitilius.editoriallab.process.EngineClient;
import com.digitilius.editoriallab.process.EngineExternalJob;
import com.digitilius.editoriallab.sources.url.UrlFetchTestSupport;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import tools.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.jmix.core.DataManager;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@Import({UrlFetchTestSupport.class, DigestCollectHandlerTestFakes.class})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
    "main.datasource.url=jdbc:hsqldb:mem:digest_collect_handler_it;DB_CLOSE_DELAY=-1",
    "editorial.engine.enabled=true",
    "editorial.engine.worker.enabled=true",
    "editorial.engine.worker.worker-id=digest-collect-test-worker"
})
class DigestCollectHandlerTest {

    @Autowired
    ExternalJobHandlerRegistry handlerRegistry;

    @Autowired
    EngineWorkerProperties workerProperties;

    ExternalJobHandler handler;

    @Autowired
    DataManager dataManager;

    @Autowired
    org.springframework.context.ApplicationContext applicationContext;

    @Autowired
    FakeLlmGateway fakeLlmGateway;

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @MockitoBean
    EngineClient engineClient;

    private HttpServer server;
    private int port;

    EditorialOffice office;
    EditorialOffice otherOffice;

    @BeforeAll
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        port = server.getAddress().getPort();
        server.createContext("/good", DigestCollectHandlerTest::goodFeed);
        server.createContext("/bad", exchange -> {
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterAll
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @BeforeEach
    void seed() {
        handler = handlerRegistry.require(DigestCycleProcess.TOPIC_DIGEST_COLLECT);
        fakeLlmGateway.reset();
        office = dataManager.create(EditorialOffice.class);
        office.setName("Digest collect office");
        office.setSlug("digest-collect-" + System.nanoTime());
        office.setStatus(EditorialOfficeStatus.ACTIVE);
        office = dataManager.save(office);

        otherOffice = dataManager.create(EditorialOffice.class);
        otherOffice.setName("Other digest office");
        otherOffice.setSlug("digest-collect-other-" + System.nanoTime());
        otherOffice.setStatus(EditorialOfficeStatus.ACTIVE);
        otherOffice = dataManager.save(otherOffice);
    }

    @Test
    void collectsItemsAndMovesToSelection() throws Exception {
        fakeLlmGateway.enqueueSuccess(
                "digest.item_enrich",
                OBJECT_MAPPER.readTree(
                        """
                        {"items":[{"index":0,"summary":"Кратко","recommendation":"Да"}]}"""));
        Digest digest = newCollectingDigest(office);
        addFeedSource(office, feedUrl("/good"), OfficeFeedSourceKind.RSS);
        addBrokenFeedSource(office);

        handler.handle(context(digest.getId(), office.getId()));

        Digest reloaded = reloadDigest(digest.getId());
        assertThat(reloaded.getStatus()).isEqualTo(DigestStatus.SELECTION);
        assertThat(reloaded.getPeriodStart()).isNotNull();
        assertThat(reloaded.getPeriodEnd()).isNotNull();
        List<DigestItem> items = itemsForDigest(digest.getId());
        assertThat(items).hasSize(1);
        assertThat(items.getFirst().getSummary()).isEqualTo("Кратко");
        assertThat(items.getFirst().getSourceUrl()).isEqualTo("https://example.com/collected-1");
    }

    @Test
    void runnerPollCompletesDigestCollectJob() throws Exception {
        fakeLlmGateway.enqueueFailure(
                "digest.item_enrich", new LlmException("connectionNotConfigured", "none"));
        Digest digest = newCollectingDigest(office);
        addFeedSource(office, feedUrl("/good"), OfficeFeedSourceKind.RSS);
        EngineExternalJob job = new EngineExternalJob(
                "job-runner-" + System.nanoTime(),
                DigestCycleProcess.ELEMENT_ST_COLLECT,
                "pi-runner",
                "ex-runner",
                office.getId().toString(),
                3,
                List.of(new EngineExternalJob.RestVariable(
                        DigestCycleProcess.VAR_DIGEST_ID, "string", digest.getId().toString())));
        when(engineClient.acquire(eq(DigestCycleProcess.TOPIC_DIGEST_COLLECT), any(), anyInt(), anyString()))
                .thenReturn(List.of(job));

        EngineExternalJobTestDriver.pollOnce(applicationContext);

        verify(engineClient).complete(eq(job.id()), anyString(), any());
        verify(engineClient, never()).fail(eq(job.id()), anyString(), anyString(), anyInt(), any());
        assertThat(reloadDigest(digest.getId()).getStatus()).isEqualTo(DigestStatus.SELECTION);
        assertThat(itemsForDigest(digest.getId())).hasSize(1);
    }

    @Test
    void secondRunDoesNotDuplicate() throws Exception {
        fakeLlmGateway.enqueueSuccess(
                "digest.item_enrich",
                OBJECT_MAPPER.readTree("{\"items\":[{\"index\":0,\"summary\":\"A\",\"recommendation\":null}]}"));
        Digest digest = newCollectingDigest(office);
        addFeedSource(office, feedUrl("/good"), OfficeFeedSourceKind.RSS);
        handler.handle(context(digest.getId(), office.getId()));
        assertThat(itemsForDigest(digest.getId())).hasSize(1);

        handler.handle(context(digest.getId(), office.getId()));
        assertThat(itemsForDigest(digest.getId())).hasSize(1);
        assertThat(reloadDigest(digest.getId()).getStatus()).isEqualTo(DigestStatus.SELECTION);
    }

    @Test
    void llmUnavailableUsesFallback() throws Exception {
        fakeLlmGateway.enqueueFailure(
                "digest.item_enrich", new LlmException("connectionNotConfigured", "none"));
        Digest digest = newCollectingDigest(office);
        addFeedSource(office, feedUrl("/good"), OfficeFeedSourceKind.RSS);
        handler.handle(context(digest.getId(), office.getId()));
        DigestItem item = itemsForDigest(digest.getId()).getFirst();
        assertThat(item.getSummary()).isNotBlank();
        assertThat(item.getRecommendation()).isNull();
    }

    @Test
    void wrongOfficeIsPermanentFailure() {
        Digest digest = newCollectingDigest(office);
        assertThatThrownBy(() -> handler.handle(context(digest.getId(), otherOffice.getId())))
                .isInstanceOf(ExternalJobPermanentFailureException.class);
    }

    @Test
    void missingDigestIdIsPermanentFailure() {
        EngineExternalJob job = new EngineExternalJob(
                "job-x",
                DigestCycleProcess.ELEMENT_ST_COLLECT,
                "pi-missing",
                "ex",
                office.getId().toString(),
                3,
                List.of());
        ExternalJobContext context = new ExternalJobContextImpl(job, workerProperties);
        assertThatThrownBy(() -> handler.handle(context))
                .isInstanceOf(ExternalJobPermanentFailureException.class);
    }

  private Digest newCollectingDigest(EditorialOffice targetOffice) {
        Digest digest = dataManager.create(Digest.class);
        digest.setOffice(targetOffice);
        digest.setStatus(DigestStatus.COLLECTING);
        digest.setPeriodStart(OffsetDateTime.parse("2024-12-01T00:00:00Z"));
        digest.setPeriodEnd(OffsetDateTime.parse("2025-12-31T23:59:59Z"));
        return dataManager.save(digest);
    }

    private void addFeedSource(EditorialOffice targetOffice, String url, OfficeFeedSourceKind kind) {
        OfficeFeedSource source = dataManager.create(OfficeFeedSource.class);
        source.setOffice(targetOffice);
        source.setUrl(url);
        source.setKind(kind);
        source.setTitle("Test feed");
        dataManager.save(source);
    }

    private void addBrokenFeedSource(EditorialOffice targetOffice) {
        OfficeFeedSource source = dataManager.create(OfficeFeedSource.class);
        source.setOffice(targetOffice);
        source.setUrl(feedUrl("/bad"));
        source.setKind(OfficeFeedSourceKind.RSS);
        dataManager.save(source);
    }

    private String feedUrl(String path) {
        return "http://" + UrlFetchTestSupport.TEST_HOST + ":" + port + path;
    }

    private ExternalJobContext context(UUID digestId, UUID tenantOfficeId) {
        EngineExternalJob job = new EngineExternalJob(
                "job-" + System.nanoTime(),
                DigestCycleProcess.ELEMENT_ST_COLLECT,
                "pi-1",
                "ex-1",
                tenantOfficeId.toString(),
                3,
                List.of(new EngineExternalJob.RestVariable(
                        DigestCycleProcess.VAR_DIGEST_ID, "string", digestId.toString())));
        return new ExternalJobContextImpl(job, workerProperties);
    }

    private Digest reloadDigest(UUID id) {
        return dataManager.load(Digest.class).id(id).one();
    }

    private List<DigestItem> itemsForDigest(UUID digestId) {
        return dataManager.load(DigestItem.class)
                .query("select i from editlab_DigestItem i where i.digest.id = :digestId")
                .parameter("digestId", digestId)
                .list();
    }

    private static void goodFeed(HttpExchange exchange) throws IOException {
        String xml = """
                <?xml version="1.0"?>
                <rss version="2.0"><channel>
                  <item>
                    <title>Collected</title>
                    <link>https://example.com/collected-1</link>
                    <pubDate>Sat, 07 Dec 2024 12:00:00 GMT</pubDate>
                    <description>Body text</description>
                  </item>
                </channel></rss>""";
        byte[] bytes = xml.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/rss+xml; charset=utf-8");
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}