// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.conversion.PandocRunner;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Import;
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
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Step 1.6 acceptance on the synthetic docx fixture through the HTTP API: import, article creation, images
 * by signed URL without Bearer, markdown and docx export.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
class ImportExportAcceptanceApiTest {

    private static final String PASSWORD = "secret";
    private static final String DOCX_TYPE =
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

    @Autowired
    DataManager dataManager;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    ContentStorage contentStorage;

    @Autowired
    PandocRunner pandocRunner;

    @Value("${local.server.port}")
    int port;

    @TempDir
    Path tempDir;

    PkceTestClient client;
    final HttpClient http = HttpClient.newHttpClient();

    final List<RoleAssignmentEntity> roleAssignments = new ArrayList<>();
    final List<Membership> memberships = new ArrayList<>();
    final List<User> users = new ArrayList<>();
    final List<EditorialOffice> offices = new ArrayList<>();

    User authorUser;
    User colleagueUser;
    User outsiderUser;
    EditorialOffice memberOffice;
    EditorialOffice otherOffice;

    @BeforeEach
    void setUp() {
        client = new PkceTestClient(port, objectMapper);
        memberOffice = createOffice("Import office", "import-office");
        otherOffice = createOffice("Other import office", "import-other");
        authorUser = createApiUser("import-author");
        colleagueUser = createApiUser("import-colleague");
        outsiderUser = createApiUser("import-outsider");
        memberships.add(createMembership(authorUser, memberOffice));
        memberships.add(createMembership(colleagueUser, memberOffice));
        memberships.add(createMembership(outsiderUser, otherOffice));
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.prepareOfficeTeardown(dataManager, offices);
        offices.forEach(this::removeOfficeExports);
        offices.forEach(this::removeOfficeImports);
        offices.forEach(this::removeOfficeMedia);
        offices.forEach(this::removeOfficeArticles);
        roleAssignments.forEach(this::remove);
        memberships.forEach(this::remove);
        users.forEach(this::remove);
        offices.forEach(this::remove);
    }

    @Test
    void fixtureTravelsThroughImportMediaAndBothExports() throws Exception {
        String token = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);
        byte[] docx;
        try (var in = getClass().getResourceAsStream("/fixtures/report.docx")) {
            docx = in.readAllBytes();
        }

        JsonNode imported = objectMapper.readTree(uploadImport(token, memberOffice.getId(), "report.docx", docx).body());
        assertThat(imported.path("status").asString()).isEqualTo("done");
        UUID importId = UUID.fromString(imported.path("id").asString());
        HttpResponse<String> created = createFromImport(token, memberOffice.getId(), importId);
        assertThat(created.statusCode()).isEqualTo(201);
        UUID articleId = UUID.fromString(objectMapper.readTree(created.body()).path("id").asString());

        JsonNode doc = objectMapper.readTree(client.get("/api/v1/articles/" + articleId + "/draft", token).body())
                .path("doc");
        List<String> types = blockTypes(doc);
        assertThat(types).containsExactly("heading", "paragraph", "heading", "bulletList", "orderedList", "heading",
                "table", "figure", "figure", "blockquote", "codeBlock", "paragraph", "paragraph", "footnotes");

        // Every image of the document opens by its signed URL without a Bearer token.
        JsonNode media = objectMapper.readTree(client.get("/api/v1/articles/" + articleId + "/media", token).body());
        assertThat(media.size()).isEqualTo(2);
        for (JsonNode item : media) {
            HttpResponse<byte[]> image = http.send(
                    HttpRequest.newBuilder(URI.create(item.path("url").asString())).GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            assertThat(image.statusCode()).isEqualTo(200);
            assertThat(image.headers().firstValue("Content-Type")).hasValue("image/png");
            assertThat(image.body()).startsWith((byte) 0x89, (byte) 'P', (byte) 'N', (byte) 'G');
            assertThat(doc.toString()).contains(item.path("id").asString());
        }

        // The markdown export is a zip with both images; the docx export imports back to the same structure.
        HttpResponse<String> version = client.postJson("/api/v1/articles/" + articleId + "/versions", token, "{}");
        UUID versionId = UUID.fromString(objectMapper.readTree(version.body()).path("id").asString());
        java.util.Map<String, byte[]> zip = unzip(download(token, versionId, "md"));
        assertThat(zip.keySet()).hasSize(3).contains("article.md");
        assertThat(new String(zip.get("article.md"), StandardCharsets.UTF_8))
                .contains("# Отчёт о синтетическом проекте", "[^1]", "*Рис. 2. Вторая схема без стиля подписи*");

        byte[] exportedDocx = download(token, versionId, "docx");
        JsonNode again = objectMapper.readTree(
                uploadImport(token, memberOffice.getId(), "again.docx", exportedDocx).body());
        assertThat(again.path("status").asString()).isEqualTo("done");
        UUID againArticle = UUID.fromString(objectMapper.readTree(createFromImport(
                token, memberOffice.getId(), UUID.fromString(again.path("id").asString())).body()).path("id").asString());
        JsonNode againDoc = objectMapper.readTree(
                client.get("/api/v1/articles/" + againArticle + "/draft", token).body()).path("doc");
        assertThat(blockTypes(againDoc)).isEqualTo(types);
    }

    private byte[] download(String token, UUID versionId, String format) throws Exception {
        HttpResponse<String> export = client.postJson("/api/v1/versions/" + versionId + "/exports", token,
                "{\"format\":\"" + format + "\"}");
        assertThat(export.statusCode()).isEqualTo(201);
        URI url = URI.create(objectMapper.readTree(export.body()).path("url").asString());
        HttpResponse<byte[]> file = http.send(HttpRequest.newBuilder(url).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(file.statusCode()).isEqualTo(200);
        return file.body();
    }

    private static List<String> blockTypes(JsonNode doc) {
        List<String> types = new ArrayList<>();
        doc.path("content").forEach(block -> types.add(block.path("type").asString()));
        return types;
    }

    private static java.util.Map<String, byte[]> unzip(byte[] content) throws Exception {
        java.util.Map<String, byte[]> entries = new java.util.HashMap<>();
        try (java.util.zip.ZipInputStream zip = new java.util.zip.ZipInputStream(
                new java.io.ByteArrayInputStream(content))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                entries.put(entry.getName(), zip.readAllBytes());
            }
        }
        return entries;
    }

    private HttpResponse<String> createFromImport(String token, UUID officeId, UUID importId) throws Exception {
        String body = """
                {"office":"%s","title":"Imported report","source":"upload","importId":"%s"}
                """.formatted(officeId, importId);
        return client.postJson("/api/v1/articles", token, body);
    }

    private HttpResponse<String> uploadImport(String token, UUID officeId, String fileName, byte[] content)
            throws Exception {
        String boundary = "----import" + UUID.randomUUID();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        writePart(body, boundary, "office", null, null, officeId.toString().getBytes(StandardCharsets.UTF_8));
        writePart(body, boundary, "file", fileName, DOCX_TYPE, content);
        body.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        HttpRequest request = HttpRequest.newBuilder(local("/api/v1/imports"))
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

    private void removeOfficeImports(EditorialOffice office) {
        dataManager.load(Import.class)
                .query("select i from editlab_Import i where i.office.id = :officeId")
                .parameter("officeId", office.getId())
                .list()
                .forEach(this::remove);
    }

    private URI local(String pathAndQuery) {
        return URI.create("http://localhost:" + port + pathAndQuery);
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
