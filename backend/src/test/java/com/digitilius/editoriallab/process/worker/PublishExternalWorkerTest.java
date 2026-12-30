// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticlePublication;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.PublicationTarget;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.VersionReason;
import com.digitilius.editoriallab.process.EngineExternalJob;
import com.digitilius.editoriallab.process.TranslationCycleProcess;
import com.digitilius.editoriallab.publication.PublicationTargetService;
import com.digitilius.editoriallab.publication.PublishExternalWorker;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.sun.net.httpserver.HttpServer;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.security.UserRepository;
import io.jmix.data.PersistenceHints;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Import(PublishExternalWorkerTestFakes.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class PublishExternalWorkerTest {

    @Autowired
    PublishExternalWorker worker;

    @Autowired
    PublicationTargetService publicationTargetService;

    @Autowired
    DocumentProcessor documentProcessor;

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    @Autowired
    EngineWorkerProperties workerProperties;

    HttpServer server;
    int serverPort;
    AtomicInteger postCalls = new AtomicInteger();
    AtomicReference<String> lastPostBody = new AtomicReference<>();

    EditorialOffice office;
    Membership editor;
    Article article;
    ArticlePublication publication;

    @BeforeEach
    void setUp() throws Exception {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = dataManager.create(EditorialOffice.class);
        office.setName("Publish worker office");
        office.setSlug("publish-worker-" + System.nanoTime());
        office = dataManager.save(office);

        editor = dataManager.create(Membership.class);
        editor.setUser(admin);
        editor.setOffice(office);
        editor.setRole(MembershipRole.EDITOR);
        editor.setActive(true);
        editor = dataManager.save(editor);

        article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Worker publish article");
        article.setAuthor(editor);
        article.setState(ArticleState.DRAFT);
        article = dataManager.save(article);

        publication = dataManager.create(ArticlePublication.class);
        publication.setOffice(office);
        publication.setArticle(article);
        publication.setAiDisclosure(false);
        publication = dataManager.save(publication);

        TextVersion version = dataManager.create(TextVersion.class);
        version.setArticle(article);
        version.setOffice(office);
        version.setNumber(1);
        String documentJson = loadExampleDocument();
        var normalized = documentProcessor.normalize(documentJson);
        version.setDocument(normalized.json());
        version.setPlainText(normalized.plainText());
        version.setHash("d".repeat(64));
        version.setReason(VersionReason.MANUAL);
        version.setCommittedBy(editor);
        version = dataManager.save(version);

        Article reloaded = dataManager.load(Article.class).id(article.getId()).one();
        reloaded.setCurrentVersion(version);
        article = dataManager.save(reloaded);

        startStubServer();
    }

    @AfterEach
    void tearDown() {
        stopStubServer();
        if (office != null) {
            UUID officeId = office.getId();
            removeAll(ArticlePublication.class, "editlab_ArticlePublication", officeId);
            detachCurrentVersions(officeId);
            removeAll(TextVersion.class, "editlab_TextVersion", officeId);
            removeAll(Article.class, "editlab_Article", officeId);
            removeAll(PublicationTarget.class, "editlab_PublicationTarget", officeId);
            removeAll(Membership.class, "editlab_Membership", officeId);
            removeEntity(office);
            office = null;
        }
    }

    @Test
    void manualPathWhenOnlyInactiveTarget() throws Exception {
        saveInactiveTarget();
        ExternalJobResult result = worker.publish(context(article.getId(), office.getId(), null));
        assertThat(result).isEqualTo(ExternalJobResult.EMPTY);
        assertThat(postCalls.get()).isZero();
    }

    @Test
    void skipsWhenExternalIdAlreadySet() throws Exception {
        saveActiveTarget();
        publication.setExternalId("remote-1");
        dataManager.save(publication);
        ExternalJobResult result = worker.publish(context(article.getId(), office.getId(), "main"));
        assertThat(result).isEqualTo(ExternalJobResult.EMPTY);
        assertThat(postCalls.get()).isZero();
    }

    @Test
    void successPersistsExternalUrlAndPublishedUrl() throws Exception {
        saveActiveTarget();
        ExternalJobResult result = worker.publish(context(article.getId(), office.getId(), "main"));
        assertThat(result).isEqualTo(ExternalJobResult.EMPTY);
        assertThat(postCalls.get()).isEqualTo(1);

        String externalId = dataManager.loadValue(
                        "select p.externalId from editlab_ArticlePublication p where p.id = :id",
                        String.class)
                .parameter("id", publication.getId())
                .one();
        String externalUrl = dataManager.loadValue(
                        "select p.externalUrl from editlab_ArticlePublication p where p.id = :id",
                        String.class)
                .parameter("id", publication.getId())
                .one();
        UUID targetId = dataManager.loadValue(
                        "select p.targetId from editlab_ArticlePublication p where p.id = :id",
                        UUID.class)
                .parameter("id", publication.getId())
                .one();
        assertThat(externalId).isEqualTo("42");
        assertThat(externalUrl).contains("/post/42");
        assertThat(targetId).isNotNull();

        String publishedUrl = dataManager.loadValue(
                        "select a.publishedUrl from editlab_Article a where a.id = :id",
                        String.class)
                .parameter("id", article.getId())
                .one();
        assertThat(publishedUrl).isEqualTo(externalUrl);

        assertThat(lastPostBody.get()).contains("\"title\":\"Почему Kafka не очередь\"");
        assertThat(lastPostBody.get()).doesNotContain("Worker publish article");
        // The leading title heading is not repeated in the post body.
        assertThat(lastPostBody.get()).doesNotContain("<h1");
    }

    @Test
    void unknownAdapterTypeIsPermanent() {
        PublicationTarget bad = dataManager.create(PublicationTarget.class);
        bad.setOffice(office);
        bad.setAdapterType("unknown-channel");
        bad.setTargetKey("bad");
        bad.setEndpoint("https://example.com");
        bad.setActive(true);
        bad = dataManager.save(bad);
        try {
            assertThatThrownBy(() -> worker.publish(context(article.getId(), office.getId(), "bad")))
                    .isInstanceOf(ExternalJobPermanentFailureException.class);
        } finally {
            dataManager.remove(bad);
        }
    }

    private void saveActiveTarget() {
        publicationTargetService.create(
                office,
                "wordpress",
                "main",
                "http://127.0.0.1:" + serverPort,
                Map.of("username", "editor", "applicationPassword", "app-pass"));
    }

    private void saveInactiveTarget() {
        PublicationTarget target = dataManager.create(PublicationTarget.class);
        target.setOffice(office);
        target.setAdapterType("wordpress");
        target.setTargetKey("legacy");
        target.setEndpoint("http://127.0.0.1:" + serverPort);
        target.setActive(false);
        dataManager.save(target);
    }

    private void startStubServer() throws IOException {
        postCalls.set(0);
        lastPostBody.set(null);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        serverPort = server.getAddress().getPort();
        server.createContext("/wp-json/wp/v2/posts", exchange -> {
            if (exchange.getRequestURI().getQuery() != null
                    && exchange.getRequestURI().getQuery().contains("slug=")) {
                byte[] bytes = "[]".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            } else {
                postCalls.incrementAndGet();
                lastPostBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                String body = "{\"id\":42,\"link\":\"http://127.0.0.1:" + serverPort + "/post/42\"}";
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(201, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
            exchange.close();
        });
        server.start();
    }

    private void stopStubServer() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    private ExternalJobContext context(UUID articleId, UUID officeId, String targetKey) {
        List<EngineExternalJob.RestVariable> vars = new ArrayList<>();
        vars.add(new EngineExternalJob.RestVariable(
                TranslationCycleProcess.VAR_ARTICLE_ID, "string", articleId.toString()));
        if (targetKey != null) {
            vars.add(new EngineExternalJob.RestVariable(
                    TranslationCycleProcess.VAR_TARGET_KEY, "string", targetKey));
        }
        EngineExternalJob job = new EngineExternalJob(
                "job-publish",
                "stPublish",
                "pi-publish",
                "ex-publish",
                officeId.toString(),
                3,
                vars);
        return new ExternalJobContextImpl(job, workerProperties);
    }

    private String loadExampleDocument() throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/documents/document-example.json")) {
            assertThat(in).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private void removeEntity(Object entity) {
        dataManager.save(new SaveContext()
                .removing(entity)
                .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
    }

    private <T> void removeAll(Class<T> type, String entityName, UUID officeId) {
        dataManager.load(type)
                .query("select e from " + entityName + " e where e.office.id = :officeId")
                .parameter("officeId", officeId)
                .list()
                .forEach(this::removeEntity);
    }

    private void detachCurrentVersions(UUID officeId) {
        dataManager.load(Article.class)
                .query("select a from editlab_Article a where a.office.id = :officeId")
                .parameter("officeId", officeId)
                .list()
                .forEach(loaded -> {
                    loaded.setCurrentVersion(null);
                    dataManager.save(loaded);
                });
    }
}