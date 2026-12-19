// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.security;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.Media;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.User;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.PkceTestClient;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import com.digitilius.editoriallab.files.ContentStorage;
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

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exercises {@code server.forward-headers-strategy=native} for signed file URLs and session cookies.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
class ForwardedHeadersIntegrationTest {

    private static final String PASSWORD = "secret";

    @Autowired
    DataManager dataManager;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    ContentStorage contentStorage;

    @Value("${local.server.port}")
    int port;

    final HttpClient http = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    PkceTestClient client;
    final List<RoleAssignmentEntity> roleAssignments = new ArrayList<>();
    final List<Membership> memberships = new ArrayList<>();
    final List<User> users = new ArrayList<>();
    final List<EditorialOffice> offices = new ArrayList<>();

    User authorUser;
    EditorialOffice office;

    @BeforeEach
    void setUp() {
        client = new PkceTestClient(port, objectMapper);
        office = createOffice("Forwarded headers office", "fwd-office");
        authorUser = createApiUser("fwd-author");
        memberships.add(createMembership(authorUser, office));
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.prepareOfficeTeardown(dataManager, offices);
        offices.forEach(this::removeOfficeMedia);
        offices.forEach(this::removeOfficeArticles);
        roleAssignments.forEach(this::removeQuietly);
        memberships.forEach(this::removeQuietly);
        users.forEach(this::removeQuietly);
        offices.forEach(this::removeQuietly);
    }

    @Test
    void forwardedHttpsProducesHttpsSignedMediaUrl() throws Exception {
        String token = client.obtainAccessToken(authorUser.getUsername(), PASSWORD);
        UUID articleId = createArticle(token, "Article with forwarded proto");
        byte[] png = syntheticPng();

        HttpResponse<String> upload = uploadMedia(
                token, articleId, "diagram.png", "image/png", png, null,
                "X-Forwarded-Proto", "https");
        assertThat(upload.statusCode()).isEqualTo(201);
        String url = objectMapper.readTree(upload.body()).path("url").asString();
        assertThat(url).startsWith("https://");
        assertThat(url).contains("/files/media/");
    }

    @Test
    void sessionCookieSecureWhenForwardedHttps() throws Exception {
        HttpResponse<String> response = get("/as-login", "X-Forwarded-Proto", "https");
        assertThat(response.statusCode()).isEqualTo(200);
        String cookie = findSessionCookie(response);
        assertCookieAttributes(cookie, true);
    }

    @Test
    void plainHttpLoginPageDoesNotRequireSecureCookie() throws Exception {
        HttpResponse<String> response = get("/as-login");
        assertThat(response.statusCode()).isEqualTo(200);
        String cookie = findSessionCookie(response);
        assertCookieAttributes(cookie, false);
    }

    private HttpResponse<String> get(String path, String... extraHeaders) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(local(path)).GET();
        for (int i = 0; i + 1 < extraHeaders.length; i += 2) {
            builder.header(extraHeaders[i], extraHeaders[i + 1]);
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String findSessionCookie(HttpResponse<String> response) {
        return response.headers().allValues("set-cookie").stream()
                .filter(value -> value.toLowerCase(Locale.ROOT).startsWith("jsessionid="))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No JSESSIONID Set-Cookie in " + response.headers().map()));
    }

    private static void assertCookieAttributes(String cookie, boolean expectSecure) {
        String lower = cookie.toLowerCase(Locale.ROOT);
        assertThat(lower).contains("httponly");
        assertThat(lower).contains("samesite=lax");
        if (expectSecure) {
            assertThat(lower).contains("secure");
        } else {
            assertThat(lower).doesNotContain("secure");
        }
    }

    private HttpResponse<String> uploadMedia(String token, UUID articleId, String fileName, String contentType,
                                             byte[] content, String alt, String... extraHeaders) throws Exception {
        String boundary = "----media" + UUID.randomUUID();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        writePart(body, boundary, "article", null, null, articleId.toString().getBytes(StandardCharsets.UTF_8));
        if (alt != null) {
            writePart(body, boundary, "alt", null, null, alt.getBytes(StandardCharsets.UTF_8));
        }
        writePart(body, boundary, "file", fileName, contentType, content);
        body.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        HttpRequest.Builder builder = HttpRequest.newBuilder(local("/api/v1/media"))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary);
        for (int i = 0; i + 1 < extraHeaders.length; i += 2) {
            builder.header(extraHeaders[i], extraHeaders[i + 1]);
        }
        return http.send(builder.POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build(),
                HttpResponse.BodyHandlers.ofString());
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

    private URI local(String path) {
        return URI.create("http://localhost:" + port + path);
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
                """.formatted(office.getId(), title);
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
        EditorialOffice created = dataManager.create(EditorialOffice.class);
        created.setName(name);
        created.setSlug(slugSuffix + "-" + System.nanoTime());
        created = dataManager.save(created);
        offices.add(created);
        return created;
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
                    removeQuietly(media);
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
                            .forEach(this::removeQuietly);
                    dataManager.load(Article.class).id(article.getId()).optional().ifPresent(this::removeQuietly);
                });
    }

    private void removeQuietly(Object entity) {
        try {
            dataManager.save(new SaveContext()
                    .removing(entity)
                    .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
        } catch (RuntimeException ignored) {
            // Entity may already be gone.
        }
    }
}