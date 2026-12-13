// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.document.PastePlainTextConverter;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Event;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.entity.Media;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.files.ContentStorage;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.security.OwnArticlesRole;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.PkceTestClient;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Version export to docx and markdown with signed download URLs (step 1.6.8). All content is synthetic.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
class ExportApiIntegrationTest {

    private static final String PASSWORD = "secret";

    @Autowired
    DataManager dataManager;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    ContentStorage contentStorage;

    @Value("${local.server.port}")
    int port;

    PkceTestClient client;
    final HttpClient http = HttpClient.newHttpClient();

    final List<RoleAssignmentEntity> roleAssignments = new ArrayList<>();
    final List<Membership> memberships = new ArrayList<>();
    final List<User> users = new ArrayList<>();
    final List<EditorialOffice> offices = new ArrayList<>();

    User authorUser;
    User outsiderUser;
    EditorialOffice memberOffice;

    @BeforeEach
    void setUp() {
        client = new PkceTestClient(port, objectMapper);
        memberOffice = createOffice("Media office", "media-office");
        EditorialOffice otherOffice = createOffice("Other media office", "media-other");
        authorUser = createApiUser("media-author");
        outsiderUser = createApiUser("media-outsider");
        memberships.add(createMembership(authorUser, memberOffice));
        memberships.add(createMembership(outsiderUser, otherOffice));
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.prepareOfficeTeardown(dataManager, offices);
        offices.forEach(this::removeOfficeExports);
        offices.forEach(this::removeOfficeMedia);
        offices.forEach(this::removeOfficeArticles);
        roleAssignments.forEach(this::remove);
        memberships.forEach(this::remove);
        users.forEach(this::remove);
        offices.forEach(this::remove);
    }

    @Test
    void versionIsExportedToDocxAndMarkdownAndDownloadedBySignedUrl() throws Exception {
        String token = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);
        UUID articleId = createArticle(token, "Export with image");
        byte[] png = syntheticPng();
        UUID mediaId = mediaId(uploadMedia(token, articleId, "a.png", "image/png", png, "Diagram"));
        assertThat(putDraft(token, articleId, 0, mediaId).statusCode()).isEqualTo(200);
        UUID versionId = commit(token, articleId);

        JsonNode docx = export(token, versionId, "docx");
        assertThat(docx.path("format").asString()).isEqualTo("docx");
        URI docxUrl = URI.create(docx.path("url").asString());
        assertThat(docxUrl.getPath()).isEqualTo("/files/export/" + docx.path("id").asString());
        HttpResponse<byte[]> docxFile = getBytes(docxUrl);
        assertThat(docxFile.statusCode()).isEqualTo(200);
        assertThat(docxFile.headers().firstValue("Content-Type")).hasValueSatisfying(
                value -> assertThat(value).startsWith("application/vnd.openxmlformats-officedocument"));
        assertThat(docxFile.headers().firstValue("Content-Disposition")).hasValueSatisfying(
                value -> assertThat(value).startsWith("attachment").contains("article.docx"));
        Map<String, byte[]> docxEntries = unzip(docxFile.body());
        assertThat(docxEntries).containsKey("word/document.xml");
        assertThat(docxEntries.keySet()).anyMatch(name -> name.startsWith("word/media/"));
        assertThat(new String(docxEntries.get("word/document.xml"), StandardCharsets.UTF_8)).contains("Fig. 1. Diagram");

        JsonNode zip = export(token, versionId, "md");
        HttpResponse<byte[]> zipFile = getBytes(URI.create(zip.path("url").asString()));
        assertThat(zipFile.statusCode()).isEqualTo(200);
        assertThat(zipFile.headers().firstValue("Content-Type")).hasValue("application/zip");
        Map<String, byte[]> zipEntries = unzip(zipFile.body());
        assertThat(zipEntries.keySet()).containsExactlyInAnyOrder("article.md", "media/" + mediaId + ".png");
        assertThat(zipEntries.get("media/" + mediaId + ".png")).isEqualTo(png);
        assertThat(new String(zipEntries.get("article.md"), StandardCharsets.UTF_8))
                .contains("![Diagram](media/" + mediaId + ".png)", "*Fig. 1. Diagram*", "Intro");

        UUID plainArticle = createArticle(token, "Export without image");
        UUID plainVersion = commit(token, plainArticle);
        JsonNode md = export(token, plainVersion, "md");
        HttpResponse<byte[]> mdFile = getBytes(URI.create(md.path("url").asString()));
        assertThat(mdFile.statusCode()).isEqualTo(200);
        assertThat(mdFile.headers().firstValue("Content-Type")).hasValueSatisfying(
                value -> assertThat(value).startsWith("text/markdown"));
        assertThat(mdFile.headers().firstValue("Content-Disposition")).hasValueSatisfying(
                value -> assertThat(value).contains("article.md"));
        assertThat(new String(mdFile.body(), StandardCharsets.UTF_8).strip()).isEqualTo("Hello");

        long exportedEvents = dataManager.load(Event.class)
                .query("select e from editlab_Event e where e.article.id = :articleId and e.type = :type")
                .parameter("articleId", articleId)
                .parameter("type", EventType.EXPORTED.getId())
                .list()
                .size();
        assertThat(exportedEvents).isEqualTo(2);
    }

    @Test
    void exportFollowsArticleVisibility() throws Exception {
        String token = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);
        String outsiderToken = client.obtainAccessToken(outsiderUser.getUsername(), PASSWORD);
        UUID articleId = createArticle(token, "Private export");
        UUID versionId = commit(token, articleId);

        HttpResponse<String> denied = client.postJson("/api/v1/versions/" + versionId + "/exports", outsiderToken,
                "{\"format\":\"docx\"}");
        assertThat(denied.statusCode()).isEqualTo(404);
        assertThat(client.postJson("/api/v1/versions/" + UUID.randomUUID() + "/exports", token,
                "{\"format\":\"md\"}").statusCode()).isEqualTo(404);
        assertThat(client.postJson("/api/v1/versions/" + versionId + "/exports", token,
                "{\"format\":\"pdf\"}").statusCode()).isEqualTo(400);
    }

    private UUID commit(String token, UUID articleId) throws Exception {
        HttpResponse<String> response = client.postJson("/api/v1/articles/" + articleId + "/versions", token, "{}");
        assertThat(response.statusCode()).isEqualTo(201);
        return UUID.fromString(objectMapper.readTree(response.body()).path("id").asString());
    }

    private JsonNode export(String token, UUID versionId, String format) throws Exception {
        HttpResponse<String> response = client.postJson("/api/v1/versions/" + versionId + "/exports", token,
                "{\"format\":\"" + format + "\"}");
        assertThat(response.statusCode()).isEqualTo(201);
        return objectMapper.readTree(response.body());
    }

    private static Map<String, byte[]> unzip(byte[] content) throws Exception {
        Map<String, byte[]> entries = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(content))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                entries.put(entry.getName(), zip.readAllBytes());
            }
        }
        return entries;
    }

    private HttpResponse<String> putDraft(String token, UUID articleId, int revision, UUID mediaId) throws Exception {
        ObjectNode doc = (ObjectNode) objectMapper.readTree(PastePlainTextConverter.fromPlainText(objectMapper, "Intro"));
        ArrayNode content = doc.withArray("content");
        content.add(objectMapper.readTree("""
                {"type":"figure","content":[
                  {"type":"image","attrs":{"mediaId":"%s","alt":"Diagram"}},
                  {"type":"figcaption","content":[{"type":"text","text":"Fig. 1. Diagram"}]}]}
                """.formatted(mediaId)));
        return client.putJson("/api/v1/articles/" + articleId + "/draft", token,
                "{\"revision\":" + revision + ",\"doc\":" + objectMapper.writeValueAsString(doc) + "}");
    }

    private UUID mediaId(HttpResponse<String> upload) {
        assertThat(upload.statusCode()).isEqualTo(201);
        return UUID.fromString(objectMapper.readTree(upload.body()).path("id").asString());
    }

    private HttpResponse<String> uploadMedia(String token, UUID articleId, String fileName, String contentType,
                                             byte[] content, String alt) throws Exception {
        String boundary = "----media" + UUID.randomUUID();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        writePart(body, boundary, "article", null, null, articleId.toString().getBytes(StandardCharsets.UTF_8));
        if (alt != null) {
            writePart(body, boundary, "alt", null, null, alt.getBytes(StandardCharsets.UTF_8));
        }
        writePart(body, boundary, "file", fileName, contentType, content);
        body.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        HttpRequest request = HttpRequest.newBuilder(local("/api/v1/media"))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                .build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static void writePart(ByteArrayOutputStream body, String boundary, String name, String fileName,
                                  String contentType, byte[] content) throws Exception {
        StringBuilder head = new StringBuilder("--").append(boundary).append("\r\n")
                .append("Content-Disposition: form-data; name=\"").append(name).append('"');
        if (fileName != null) {
            head.append("; filename=\"").append(fileName).append('"');
        }
        head.append("\r\n");
        if (contentType != null) {
            head.append("Content-Type: ").append(contentType).append("\r\n");
        }
        head.append("\r\n");
        body.write(head.toString().getBytes(StandardCharsets.UTF_8));
        body.write(content);
        body.write("\r\n".getBytes(StandardCharsets.UTF_8));
    }

    private HttpResponse<byte[]> getBytes(URI url) throws Exception {
        return http.send(HttpRequest.newBuilder(url).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private URI local(String pathAndQuery) {
        return URI.create("http://localhost:" + port + pathAndQuery);
    }

    private static byte[] syntheticPng() throws Exception {
        BufferedImage image = new BufferedImage(4, 3, BufferedImage.TYPE_INT_RGB);
        image.setRGB(1, 1, 0x3366CC);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private UUID createArticle(String token, String title) throws Exception {
        String body = """
                {"office":"%s","title":"%s","source":"paste","text":"Hello"}
                """.formatted(memberOffice.getId(), title);
        HttpResponse<String> response = client.postJson("/api/v1/articles", token, body);
        assertThat(response.statusCode()).isEqualTo(201);
        return UUID.fromString(objectMapper.readTree(response.body()).path("id").asString());
    }

    private User createApiUser(String prefix) {
        User user = dataManager.create(User.class);
        user.setUsername(prefix + "-" + System.nanoTime());
        user.setPassword("{noop}" + PASSWORD);
        user = dataManager.save(user);
        users.add(user);
        assignRole(user.getUsername(), MemberRole.CODE, RoleAssignmentRoleType.RESOURCE);
        assignRole(user.getUsername(), IsolationRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
        assignRole(user.getUsername(), OwnArticlesRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
        return user;
    }

    private void assignRole(String username, String roleCode, String roleType) {
        RoleAssignmentEntity assignment = dataManager.create(RoleAssignmentEntity.class);
        assignment.setUsername(username);
        assignment.setRoleCode(roleCode);
        assignment.setRoleType(roleType);
        roleAssignments.add(dataManager.save(assignment));
    }

    private EditorialOffice createOffice(String name, String slugSuffix) {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName(name);
        office.setSlug(slugSuffix + "-" + System.nanoTime());
        office = dataManager.save(office);
        offices.add(office);
        return office;
    }

    private Membership createMembership(User user, EditorialOffice office) {
        Membership membership = dataManager.create(Membership.class);
        membership.setUser(user);
        membership.setOffice(office);
        membership.setRole(MembershipRole.AUTHOR);
        membership.setActive(true);
        return dataManager.save(membership);
    }

    private void removeOfficeExports(EditorialOffice office) {
        dataManager.load(com.digitilius.editoriallab.entity.Export.class)
                .query("select x from editlab_Export x where x.office.id = :officeId")
                .parameter("officeId", office.getId())
                .list()
                .forEach(export -> {
                    try {
                        contentStorage.delete(export.getFile());
                    } catch (RuntimeException ignored) {
                        // The file may already be gone.
                    }
                    remove(export);
                });
    }

    private void removeOfficeMedia(EditorialOffice office) {
        dataManager.load(Media.class)
                .query("select m from editlab_Media m where m.office.id = :officeId")
                .parameter("officeId", office.getId())
                .list()
                .forEach(media -> {
                    try {
                        contentStorage.delete(media.getFile());
                    } catch (RuntimeException ignored) {
                        // The file may already be gone.
                    }
                    remove(media);
                });
    }

    private void removeOfficeArticles(EditorialOffice office) {
        dataManager.load(Article.class)
                .query("select a from editlab_Article a where a.office.id = :officeId")
                .parameter("officeId", office.getId())
                .list()
                .forEach(article -> {
                    article.setCurrentVersion(null);
                    dataManager.save(article);
                    dataManager.load(TextVersion.class)
                            .query("select v from editlab_TextVersion v where v.article.id = :articleId")
                            .parameter("articleId", article.getId())
                            .list()
                            .forEach(this::remove);
                    dataManager.load(Article.class).id(article.getId()).optional().ifPresent(this::remove);
                });
    }

    private void remove(Object entity) {
        try {
            dataManager.save(new SaveContext()
                    .removing(entity)
                    .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
        } catch (RuntimeException ignored) {
            // Entity may already be gone.
        }
    }
}
