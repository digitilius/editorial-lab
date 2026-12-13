// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.document.PastePlainTextConverter;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Media;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.files.ContentStorage;
import com.digitilius.editoriallab.files.FileKind;
import com.digitilius.editoriallab.files.SignedUrlService;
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
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Image upload, signed file URLs and media references in documents (step 1.6.5). All files are synthetic.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
class MediaApiIntegrationTest {

    private static final String PASSWORD = "secret";

    @Autowired
    DataManager dataManager;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    SignedUrlService signedUrlService;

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
        offices.forEach(this::removeOfficeMedia);
        offices.forEach(this::removeOfficeArticles);
        roleAssignments.forEach(this::remove);
        memberships.forEach(this::remove);
        users.forEach(this::remove);
        offices.forEach(this::remove);
    }

    @Test
    void uploadedImageIsServedBySignedUrlAndListedForTheArticleOnly() throws Exception {
        String token = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);
        String outsiderToken = client.obtainAccessToken(outsiderUser.getUsername(), PASSWORD);
        UUID articleId = createArticle(token, "Article with an image");
        byte[] png = syntheticPng();

        HttpResponse<String> upload = uploadMedia(token, articleId, "diagram.png", "image/png", png, "Diagram");
        assertThat(upload.statusCode()).isEqualTo(201);
        JsonNode media = objectMapper.readTree(upload.body());
        UUID mediaId = UUID.fromString(media.path("id").asString());
        assertThat(media.path("alt").asString()).isEqualTo("Diagram");
        URI url = URI.create(media.path("url").asString());
        assertThat(url.getPath()).isEqualTo("/files/media/" + mediaId);

        HttpResponse<byte[]> served = getBytes(url);
        assertThat(served.statusCode()).isEqualTo(200);
        assertThat(served.body()).isEqualTo(png);
        assertThat(served.headers().firstValue("Content-Type")).hasValue("image/png");
        assertThat(served.headers().firstValue("X-Content-Type-Options")).hasValue("nosniff");
        assertThat(served.headers().firstValue("Content-Security-Policy")).hasValueSatisfying(
                value -> assertThat(value).contains("sandbox"));

        String query = url.getRawQuery();
        assertThat(getBytes(URI.create(url.toString().replace("sig=", "sig=x"))).statusCode()).isEqualTo(403);
        assertThat(getBytes(local("/files/media/" + UUID.randomUUID() + "?" + query)).statusCode()).isEqualTo(403);
        assertThat(getBytes(local("/files/export/" + mediaId + "?" + query)).statusCode()).isEqualTo(403);
        assertThat(getBytes(local("/files/media/" + mediaId)).statusCode()).isEqualTo(403);
        assertThat(getBytes(expiredUrl(mediaId)).statusCode()).isEqualTo(403);

        HttpResponse<String> list = client.get("/api/v1/articles/" + articleId + "/media", token);
        assertThat(list.statusCode()).isEqualTo(200);
        JsonNode items = objectMapper.readTree(list.body());
        assertThat(items.size()).isEqualTo(1);
        assertThat(items.get(0).path("id").asString()).isEqualTo(mediaId.toString());

        HttpResponse<String> single = client.get("/api/v1/media/" + mediaId, token);
        assertThat(single.statusCode()).isEqualTo(200);
        URI fresh = URI.create(objectMapper.readTree(single.body()).path("url").asString());
        assertThat(getBytes(fresh).body()).isEqualTo(png);

        assertThat(client.get("/api/v1/media/" + mediaId, outsiderToken).statusCode()).isEqualTo(404);
        assertThat(client.get("/api/v1/articles/" + articleId + "/media", outsiderToken).statusCode())
                .isEqualTo(404);
        assertThat(uploadMedia(outsiderToken, articleId, "x.png", "image/png", png, null).statusCode())
                .isEqualTo(404);
        assertThat(client.get("/api/v1/media/" + UUID.randomUUID(), token).statusCode()).isEqualTo(404);
    }

    @Test
    void draftMayReferenceOnlyImagesOfItsOwnArticle() throws Exception {
        String token = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);
        UUID articleId = createArticle(token, "Draft with figure");
        UUID otherArticleId = createArticle(token, "Another article");
        byte[] png = syntheticPng();
        UUID ownMedia = mediaId(uploadMedia(token, articleId, "a.png", "image/png", png, null));
        UUID foreignMedia = mediaId(uploadMedia(token, otherArticleId, "b.png", "image/png", png, null));

        HttpResponse<String> own = putDraft(token, articleId, 0, ownMedia);
        assertThat(own.statusCode()).isEqualTo(200);
        JsonNode figure = objectMapper.readTree(own.body()).path("doc").path("content").get(1);
        assertThat(figure.path("type").asString()).isEqualTo("figure");
        assertThat(figure.path("content").get(0).path("attrs").path("mediaId").asString())
                .isEqualTo(ownMedia.toString());

        HttpResponse<String> foreign = putDraft(token, articleId, 1, foreignMedia);
        assertThat(foreign.statusCode()).isEqualTo(422);
        assertThat(client.readProblem(foreign).path("code").asString()).isEqualTo("VALIDATION");

        HttpResponse<String> unknown = putDraft(token, articleId, 1, UUID.randomUUID());
        assertThat(unknown.statusCode()).isEqualTo(422);
    }

    @Test
    void uploadAcceptsOnlyRasterImagesUpToTheLimit() throws Exception {
        String token = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);
        UUID articleId = createArticle(token, "Rejected uploads");

        byte[] svg = "<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>"
                .getBytes(StandardCharsets.UTF_8);
        HttpResponse<String> svgUpload = uploadMedia(token, articleId, "a.svg", "image/svg+xml", svg, null);
        assertThat(svgUpload.statusCode()).isEqualTo(400);
        assertThat(client.readProblem(svgUpload).path("code").asString()).isEqualTo("VALIDATION");

        byte[] text = "not an image".getBytes(StandardCharsets.UTF_8);
        assertThat(uploadMedia(token, articleId, "a.png", "image/png", text, null).statusCode()).isEqualTo(400);

        byte[] tooLarge = Arrays.copyOf(syntheticPng(), 10 * 1024 * 1024 + 1);
        assertThat(uploadMedia(token, articleId, "big.png", "image/png", tooLarge, null).statusCode())
                .isEqualTo(400);

        long stored = dataManager.load(Media.class)
                .query("select m from editlab_Media m where m.article.id = :articleId")
                .parameter("articleId", articleId)
                .list()
                .size();
        assertThat(stored).isZero();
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

    private URI expiredUrl(UUID mediaId) {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        try {
            URI signed = signedUrlService.issue(FileKind.MEDIA, mediaId, Instant.now().minusSeconds(1)).url();
            return local(signed.getRawPath() + "?" + signed.getRawQuery());
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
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
