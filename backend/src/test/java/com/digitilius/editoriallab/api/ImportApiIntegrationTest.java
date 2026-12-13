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
 * Docx import and article creation from an import (step 1.6.6). The docx files are generated from
 * synthetic markdown and images.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
class ImportApiIntegrationTest {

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
        offices.forEach(this::removeOfficeImports);
        offices.forEach(this::removeOfficeMedia);
        offices.forEach(this::removeOfficeArticles);
        roleAssignments.forEach(this::remove);
        memberships.forEach(this::remove);
        users.forEach(this::remove);
        offices.forEach(this::remove);
    }

    @Test
    void docxImportCreatesArticleWithImagesServedByMediaUrls() throws Exception {
        String token = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);
        byte[] png = syntheticImage("png");
        byte[] docx = syntheticDocx(png);

        HttpResponse<String> upload = uploadImport(token, memberOffice.getId(), "report.docx", docx);
        assertThat(upload.statusCode()).isEqualTo(202);
        JsonNode imported = objectMapper.readTree(upload.body());
        UUID importId = UUID.fromString(imported.path("id").asString());
        assertThat(imported.path("status").asString()).isEqualTo("done");
        assertThat(imported.path("converter").asString()).isEqualTo("pandoc");
        assertThat(imported.path("warnings").toString()).contains("неподдерживаемом формате");

        HttpResponse<String> status = client.get("/api/v1/imports/" + importId, token);
        assertThat(status.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(status.body()).path("status").asString()).isEqualTo("done");
        String outsiderToken = client.obtainAccessToken(outsiderUser.getUsername(), PASSWORD);
        assertThat(client.get("/api/v1/imports/" + importId, outsiderToken).statusCode()).isEqualTo(404);

        String colleagueToken = client.obtainAccessToken(colleagueUser.getUsername(), PASSWORD);
        assertThat(createFromImport(colleagueToken, memberOffice.getId(), importId).statusCode()).isEqualTo(404);
        assertThat(createFromImport(outsiderToken, otherOffice.getId(), importId).statusCode()).isEqualTo(404);

        HttpResponse<String> created = createFromImport(token, memberOffice.getId(), importId);
        assertThat(created.statusCode()).isEqualTo(201);
        JsonNode article = objectMapper.readTree(created.body());
        UUID articleId = UUID.fromString(article.path("id").asString());
        assertThat(article.path("source").asString()).isEqualTo("upload");

        JsonNode doc = objectMapper.readTree(
                client.get("/api/v1/articles/" + articleId + "/draft", token).body()).path("doc");
        List<String> types = new ArrayList<>();
        doc.path("content").forEach(block -> types.add(block.path("type").asString()));
        assertThat(types).contains("heading", "figure", "table");
        JsonNode figure = null;
        for (JsonNode block : doc.path("content")) {
            if (block.path("type").asString().equals("figure")) {
                figure = block;
            }
        }
        String mediaId = figure.path("content").get(0).path("attrs").path("mediaId").asString();
        assertThat(doc.toString()).contains("Bitmap caption").doesNotContain("\"alt\":\"Bitmap\"");

        JsonNode media = objectMapper.readTree(client.get("/api/v1/articles/" + articleId + "/media", token).body());
        assertThat(media.size()).isEqualTo(1);
        assertThat(media.get(0).path("id").asString()).isEqualTo(mediaId);
        HttpResponse<byte[]> image = http.send(
                HttpRequest.newBuilder(URI.create(media.get(0).path("url").asString())).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(image.statusCode()).isEqualTo(200);
        assertThat(image.headers().firstValue("Content-Type")).hasValue("image/png");
        assertThat(image.body()).isEqualTo(png);

        HttpResponse<String> reused = createFromImport(token, memberOffice.getId(), importId);
        assertThat(reused.statusCode()).isEqualTo(400);
        assertThat(client.readProblem(reused).path("detail").asString()).contains("already been used");
    }

    @Test
    void invalidFilesAndMisuseAreRejected() throws Exception {
        String token = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);

        HttpResponse<String> notZip = uploadImport(token, memberOffice.getId(), "a.docx",
                "plain text".getBytes(StandardCharsets.UTF_8));
        assertThat(notZip.statusCode()).isEqualTo(400);
        assertThat(uploadImport(token, otherOffice.getId(), "a.docx", syntheticDocx(syntheticImage("png")))
                .statusCode()).isEqualTo(403);

        HttpResponse<String> broken = uploadImport(token, memberOffice.getId(), "broken.docx", brokenZip());
        assertThat(broken.statusCode()).isEqualTo(202);
        JsonNode failed = objectMapper.readTree(broken.body());
        assertThat(failed.path("status").asString()).isEqualTo("failed");
        assertThat(failed.path("warnings").get(0).asString()).contains("Не удалось прочитать файл");
        UUID failedId = UUID.fromString(failed.path("id").asString());
        assertThat(createFromImport(token, memberOffice.getId(), failedId).statusCode()).isEqualTo(400);

        String uploadWithoutImport = """
                {"office":"%s","title":"No import","source":"upload"}
                """.formatted(memberOffice.getId());
        assertThat(client.postJson("/api/v1/articles", token, uploadWithoutImport).statusCode()).isEqualTo(400);
        String pasteWithImport = """
                {"office":"%s","title":"Paste","source":"paste","importId":"%s"}
                """.formatted(memberOffice.getId(), failedId);
        assertThat(client.postJson("/api/v1/articles", token, pasteWithImport).statusCode()).isEqualTo(400);
        assertThat(createFromImport(token, memberOffice.getId(), UUID.randomUUID()).statusCode()).isEqualTo(404);
    }

    private HttpResponse<String> createFromImport(String token, UUID officeId, UUID importId) throws Exception {
        String body = """
                {"office":"%s","title":"Imported report","source":"upload","importId":"%s"}
                """.formatted(officeId, importId);
        return client.postJson("/api/v1/articles", token, body);
    }

    private byte[] syntheticDocx(byte[] png) throws Exception {
        Path resources = Files.createDirectories(tempDir.resolve("res-" + UUID.randomUUID()));
        Files.write(resources.resolve("diagram.png"), png);
        Files.write(resources.resolve("bitmap.bmp"), syntheticImage("bmp"));
        String markdown = String.join("\n",
                "# Synthetic report",
                "",
                "A paragraph with **bold** text.",
                "",
                "![Diagram](diagram.png)",
                "",
                "| Key | Value |",
                "|-----|-------|",
                "| a   | 1     |",
                "",
                "![Bitmap](bitmap.bmp)",
                "",
                "Bitmap caption follows the image.");
        String ast = pandocRunner.markdownToAst(markdown);
        Path docx = resources.resolve("report.docx");
        pandocRunner.astToDocx(ast, resources, docx);
        return Files.readAllBytes(docx);
    }

    private static byte[] brokenZip() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("readme.txt"));
            zip.write("not a word document".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return out.toByteArray();
    }

    private static byte[] syntheticImage(String format) throws Exception {
        BufferedImage image = new BufferedImage(4, 3, BufferedImage.TYPE_INT_RGB);
        image.setRGB(1, 1, 0x3366CC);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, format, out);
        return out.toByteArray();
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
