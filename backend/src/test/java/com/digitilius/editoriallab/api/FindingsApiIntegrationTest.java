// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.checks.anchor.AnchorResolver;
import com.digitilius.editoriallab.checks.anchor.ResolvedAnchor;
import com.digitilius.editoriallab.checks.input.CheckInputService;
import com.digitilius.editoriallab.checks.model.AnchorDraft;
import com.digitilius.editoriallab.checks.model.TextBlock;
import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.document.DocumentTextIndex;
import com.digitilius.editoriallab.entity.Anchor;
import com.digitilius.editoriallab.entity.AnchorStatus;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingStatus;
import com.digitilius.editoriallab.entity.FindingType;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.Source;
import com.digitilius.editoriallab.entity.SourceKind;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.security.EditorRole;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.security.OwnArticlesRole;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.OpenApiResponseValidator;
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

import java.io.InputStream;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
public class FindingsApiIntegrationTest {

    protected static final String PARAGRAPH_ID = "b_p1a0000002";
    protected static final String HEADING_ID = "b_h1a0000001";
    protected static final String PASSWORD = "secret";

    @Autowired
    protected DataManager dataManager;

    @Autowired
    protected ObjectMapper objectMapper;

    @Autowired
    protected DocumentProcessor documentProcessor;

    @Autowired
    protected CheckInputService checkInputService;

    @Value("${local.server.port}")
    protected int port;

    protected PkceTestClient client;

    protected final List<RoleAssignmentEntity> roleAssignments = new ArrayList<>();
    protected final List<Membership> memberships = new ArrayList<>();
    protected final List<User> users = new ArrayList<>();
    protected final List<EditorialOffice> offices = new ArrayList<>();
    protected final List<UUID> articleIds = new ArrayList<>();
    protected final List<UUID> findingIds = new ArrayList<>();

    protected EditorialOffice memberOffice;
    protected EditorialOffice otherOffice;
    protected User authorA;
    protected User authorB;
    protected User editorUser;
    protected User otherOfficeAuthor;

    @BeforeEach
    protected void setUp() {
        client = new PkceTestClient(port, objectMapper);

        memberOffice = createOffice("Findings office", "findings-office");
        otherOffice = createOffice("Findings other office", "findings-other");

        authorA = createApiUser("findings-author-a");
        authorB = createApiUser("findings-author-b");
        editorUser = createEditorApiUser("findings-editor");
        otherOfficeAuthor = createApiUser("findings-other-author");

        memberships.add(createMembership(authorA, memberOffice, MembershipRole.AUTHOR, true));
        memberships.add(createMembership(authorB, memberOffice, MembershipRole.AUTHOR, true));
        memberships.add(createMembership(editorUser, memberOffice, MembershipRole.EDITOR, true));
        memberships.add(createMembership(otherOfficeAuthor, otherOffice, MembershipRole.AUTHOR, true));
    }

    @AfterEach
    protected void tearDown() {
        TestEventCleanup.prepareOfficeTeardown(dataManager, offices);
        articleIds.forEach(this::removeArticle);
        offices.forEach(this::removeOfficeArtifacts);
        roleAssignments.forEach(this::removeIgnoringMembershipRule);
        memberships.forEach(this::removeIgnoringMembershipRule);
        users.forEach(this::removeIgnoringMembershipRule);
        offices.forEach(this::removeIgnoringMembershipRule);
    }

    @Test
    void happyPathValidatesAgainstOpenApi() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Findings happy");
        TextVersion v1 = commitExampleDocument(token, articleId);
        Finding finding = seedFindingWithAnchor(v1, PARAGRAPH_ID, "KRaft", FindingType.STYLE, FindingSeverity.ADVISORY,
                FindingStatus.OPEN);
        seedSource(finding, SourceKind.WEB, "https://example.com/doc", "Example", "snippet");

        String path = findingsPath(articleId);
        HttpResponse<String> response = client.get("/api/v1" + path, token);
        assertThat(response.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(path, response);
        JsonNode body = objectMapper.readTree(response.body());
        assertThat(body).hasSize(1);
        assertThat(body.get(0).path("id").asString()).isEqualTo(finding.getId().toString());
    }

    @Test
    void defaultVersionMatchesExplicitCurrent() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Default version");
        TextVersion v1 = commitExampleDocument(token, articleId);
        seedFindingWithAnchor(v1, PARAGRAPH_ID, "3.7", FindingType.FACT, FindingSeverity.MANDATORY,
                FindingStatus.OPEN);

        String path = findingsPath(articleId);
        HttpResponse<String> implicitVersion = client.get("/api/v1" + path, token);
        HttpResponse<String> explicitVersion =
                client.get("/api/v1" + path + "?version=" + v1.getId(), token);
        assertThat(implicitVersion.statusCode()).isEqualTo(200);
        assertThat(explicitVersion.statusCode()).isEqualTo(200);
        assertThat(implicitVersion.body()).isEqualTo(explicitVersion.body());
    }

    @Test
    void noCommittedVersionReturnsEmptyList() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "No version");

        String path = findingsPath(articleId);
        HttpResponse<String> response = client.get("/api/v1" + path, token);
        assertThat(response.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(path, response);
        assertThat(objectMapper.readTree(response.body())).isEmpty();
    }

    @Test
    void filtersByTypeSeverityAndStatus() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Filters");
        TextVersion v1 = commitExampleDocument(token, articleId);
        seedFindingWithAnchor(v1, PARAGRAPH_ID, "KRaft", FindingType.STYLE, FindingSeverity.ADVISORY,
                FindingStatus.OPEN);
        seedFindingWithAnchor(v1, PARAGRAPH_ID, "3.7", FindingType.FACT, FindingSeverity.MANDATORY,
                FindingStatus.IN_PROGRESS);
        Finding withdrawn = seedFindingWithAnchor(v1, HEADING_ID, "Kafka", FindingType.RISK,
                FindingSeverity.ADVISORY, FindingStatus.WITHDRAWN);

        String base = findingsPath(articleId);
        assertThat(findingsCount(client.get("/api/v1" + base + "?type=style", token))).isEqualTo(1);
        assertThat(findingsCount(client.get("/api/v1" + base + "?severity=mandatory", token))).isEqualTo(1);
        assertThat(findingsCount(client.get("/api/v1" + base + "?status=inProgress", token))).isEqualTo(1);
        HttpResponse<String> combined = client.get(
                "/api/v1" + base + "?type=risk&status=withdrawn", token);
        assertThat(combined.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(base, combined);
        assertThat(objectMapper.readTree(combined.body()).get(0).path("id").asString())
                .isEqualTo(withdrawn.getId().toString());
    }

    @Test
    void olderVersionReturnsAnchorsForThatVersionOnly() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Version scope");
        TextVersion v1 = commitExampleDocument(token, articleId);
        Finding v1Finding = seedFindingWithAnchor(v1, PARAGRAPH_ID, "KRaft", FindingType.STYLE,
                FindingSeverity.ADVISORY, FindingStatus.OPEN);

        TextVersion v2 = commitModifiedExample(token, articleId, doc ->
                setBlockPlainText(doc, PARAGRAPH_ID, "В версии 9.9 появился KRaft."));
        Finding v2Only = seedFindingWithAnchor(v2, PARAGRAPH_ID, "9.9", FindingType.FACT,
                FindingSeverity.MANDATORY, FindingStatus.OPEN);

        String pathV1 = findingsPath(articleId) + "?version=" + v1.getId();
        HttpResponse<String> onV1 = client.get("/api/v1" + pathV1, token);
        assertThat(onV1.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(findingsPath(articleId), onV1);
        JsonNode v1Body = objectMapper.readTree(onV1.body());
        assertThat(v1Body).hasSize(1);
        assertThat(v1Body.get(0).path("id").asString()).isEqualTo(v1Finding.getId().toString());
        assertThat(v1Body.get(0).path("anchors").get(0).path("versionId").asString())
                .isEqualTo(v1.getId().toString());

        String pathV2 = findingsPath(articleId) + "?version=" + v2.getId();
        HttpResponse<String> onV2 = client.get("/api/v1" + pathV2, token);
        assertThat(findingsCount(onV2)).isEqualTo(2);
        assertThat(onV2.body()).contains(v2Only.getId().toString());
    }

    @Test
    void wholeDocumentAndPlaceNotFoundIncludedWithEmptyAnchors() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Whole doc");
        TextVersion v1 = commitExampleDocument(token, articleId);
        seedWholeDocumentFinding(v1, false);
        seedWholeDocumentFinding(v1, true);

        String path = findingsPath(articleId);
        HttpResponse<String> response = client.get("/api/v1" + path, token);
        assertThat(response.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(path, response);
        JsonNode body = objectMapper.readTree(response.body());
        assertThat(body).hasSize(2);
        assertThat(body.get(0).path("anchors")).isEmpty();
        assertThat(body.get(1).path("anchors")).isEmpty();
        assertThat(body.get(1).path("placeNotFound").asBoolean()).isTrue();
    }

    @Test
    void multiAnchorOrderFollowsDocumentOrder() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Anchor order");
        TextVersion v1 = commitExampleDocument(token, articleId);
        seedFindingWithTwoAnchors(v1);

        String path = findingsPath(articleId);
        HttpResponse<String> response = client.get("/api/v1" + path, token);
        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode anchors = objectMapper.readTree(response.body()).get(0).path("anchors");
        assertThat(anchors).hasSize(2);
        assertThat(anchors.get(0).path("blockId").asString()).isEqualTo(HEADING_ID);
        assertThat(anchors.get(1).path("blockId").asString()).isEqualTo(PARAGRAPH_ID);
    }

    @Test
    void suggestionAutoFixAndSources() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Suggestion");
        TextVersion v1 = commitExampleDocument(token, articleId);
        Finding finding = seedFindingWithAnchor(v1, PARAGRAPH_ID, "KRaft", FindingType.STYLE,
                FindingSeverity.ADVISORY, FindingStatus.OPEN);
        finding.setAutoFix(true);
        finding.setSuggestion("{\"replace\":\"CRAFT\"}");
        dataManager.save(finding);
        seedSource(finding, SourceKind.WEB, "https://a.example", "A", "one");
        seedSource(finding, SourceKind.DICTIONARY, null, "B", "two");

        String path = findingsPath(articleId);
        HttpResponse<String> response = client.get("/api/v1" + path, token);
        assertThat(response.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(path, response);
        JsonNode node = objectMapper.readTree(response.body()).get(0);
        assertThat(node.path("autoFix").asBoolean()).isTrue();
        assertThat(node.path("suggestion").path("replace").asString()).isEqualTo("CRAFT");
        assertThat(node.path("sources")).hasSize(2);
    }

    @Test
    void unknownArticleReturns404() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = UUID.randomUUID();
        HttpResponse<String> response = client.get("/api/v1" + findingsPath(articleId), token);
        assertThat(response.statusCode()).isEqualTo(404);
    }

    @Test
    void unknownOrForeignVersionReturns404() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(token, "Version 404");
        commitExampleDocument(token, articleId);

        String otherToken = client.obtainAccessToken(otherOfficeAuthor.getUsername(), PASSWORD);
        UUID otherArticle = createArticleInOffice(otherToken, otherOffice, "Other");
        TextVersion otherVersion = commitExampleDocument(otherToken, otherArticle);

        HttpResponse<String> unknown =
                client.get("/api/v1" + findingsPath(articleId) + "?version=" + UUID.randomUUID(), token);
        assertThat(unknown.statusCode()).isEqualTo(404);

        HttpResponse<String> foreign = client.get(
                "/api/v1" + findingsPath(articleId) + "?version=" + otherVersion.getId(), token);
        assertThat(foreign.statusCode()).isEqualTo(404);
    }

    @Test
    void unauthenticatedReturns401() throws Exception {
        HttpResponse<String> response =
                client.get("/api/v1" + findingsPath(UUID.randomUUID()), null);
        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(client.readProblem(response).path("code").asString()).isEqualTo("UNAUTHENTICATED");
    }

    @Test
    void authorCannotSeePeerArticle() throws Exception {
        String tokenA = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        String tokenB = client.obtainAccessToken(authorB.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(tokenA, "Peer isolation");
        commitExampleDocument(tokenA, articleId);

        HttpResponse<String> response = client.get("/api/v1" + findingsPath(articleId), tokenB);
        assertThat(response.statusCode()).isEqualTo(404);
    }

    @Test
    void crossOfficeArticleReturns404() throws Exception {
        String otherToken = client.obtainAccessToken(otherOfficeAuthor.getUsername(), PASSWORD);
        UUID otherArticle = createArticleInOffice(otherToken, otherOffice, "Cross office");
        commitExampleDocument(otherToken, otherArticle);

        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        HttpResponse<String> response = client.get("/api/v1" + findingsPath(otherArticle), token);
        assertThat(response.statusCode()).isEqualTo(404);
    }

    @Test
    void editorSeesAuthorFindings() throws Exception {
        String authorToken = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        UUID articleId = createArticleViaApi(authorToken, "Editor view");
        TextVersion v1 = commitExampleDocument(authorToken, articleId);
        seedFindingWithAnchor(v1, PARAGRAPH_ID, "KRaft", FindingType.STYLE, FindingSeverity.ADVISORY,
                FindingStatus.OPEN);

        String editorToken = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        String path = findingsPath(articleId);
        HttpResponse<String> response = client.get("/api/v1" + path, editorToken);
        assertThat(response.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(path, response);
        assertThat(objectMapper.readTree(response.body())).hasSize(1);
    }

    protected int findingsCount(HttpResponse<String> response) throws Exception {
        assertThat(response.statusCode()).isEqualTo(200);
        return objectMapper.readTree(response.body()).size();
    }

    protected static String findingsPath(UUID articleId) {
        return "/articles/" + articleId + "/findings";
    }

    protected TextVersion commitExampleDocument(String token, UUID articleId) throws Exception {
        String json = documentProcessor.normalize(loadExampleDocument()).json();
        int revision = objectMapper.readTree(
                client.get("/api/v1/articles/" + articleId + "/draft", token).body())
                .path("revision").asInt();
        client.putJson("/api/v1/articles/" + articleId + "/draft", token,
                "{\"revision\":" + revision + ",\"doc\":" + json + "}");
        HttpResponse<String> commit =
                client.postJson("/api/v1/articles/" + articleId + "/versions", token, "{}");
        assertThat(commit.statusCode()).isEqualTo(201);
        UUID versionId = UUID.fromString(objectMapper.readTree(commit.body()).path("id").asString());
        return dataManager.load(TextVersion.class).id(versionId).one();
    }

    private TextVersion commitModifiedExample(String token, UUID articleId, DocumentMutator mutator)
            throws Exception {
        JsonNode doc = objectMapper.readTree(loadExampleDocument());
        mutator.mutate(doc);
        String json = documentProcessor.normalize(objectMapper.writeValueAsString(doc)).json();
        int revision = objectMapper.readTree(
                client.get("/api/v1/articles/" + articleId + "/draft", token).body())
                .path("revision").asInt();
        client.putJson("/api/v1/articles/" + articleId + "/draft", token,
                "{\"revision\":" + revision + ",\"doc\":" + json + "}");
        HttpResponse<String> commit =
                client.postJson("/api/v1/articles/" + articleId + "/versions", token, "{}");
        assertThat(commit.statusCode()).isEqualTo(201);
        UUID versionId = UUID.fromString(objectMapper.readTree(commit.body()).path("id").asString());
        return dataManager.load(TextVersion.class).id(versionId).one();
    }

    protected Finding seedFindingWithAnchor(
            TextVersion version,
            String blockId,
            String quoteSubstring,
            FindingType type,
            FindingSeverity severity,
            FindingStatus status) {
        DocumentTextIndex index = checkInputService.indexTextVersion(version);
        TextBlock block = index.blocks().stream()
                .filter(b -> b.blockId().equals(blockId))
                .map(b -> new TextBlock(b.blockId(), b.type(), b.text()))
                .findFirst()
                .orElseThrow();
        int start = block.text().indexOf(quoteSubstring);
        assertThat(start).isGreaterThanOrEqualTo(0);
        ResolvedAnchor resolved = AnchorResolver.resolveByOffsets(
                new AnchorDraft.ByOffsets(blockId, start, start + quoteSubstring.length()),
                Map.of(blockId, block));

        Finding finding = dataManager.create(Finding.class);
        finding.setArticle(version.getArticle());
        finding.setOffice(version.getOffice());
        finding.setType(type);
        finding.setSeverity(severity);
        finding.setTitle("Finding " + type.getId());
        finding.setAutoFix(false);
        finding.setStatus(status);
        finding.setNeedsRecheck(false);

        Anchor anchor = dataManager.create(Anchor.class);
        anchor.setFinding(finding);
        anchor.setOffice(version.getOffice());
        anchor.setTextVersion(version);
        anchor.setBlockId(resolved.blockId());
        anchor.setStartOffset(resolved.startOffset());
        anchor.setEndOffset(resolved.endOffset());
        anchor.setQuote(resolved.quote());
        anchor.setPrefix(resolved.prefix());
        anchor.setSuffix(resolved.suffix());
        anchor.setStatus(AnchorStatus.EXACT);

        dataManager.save(new SaveContext().saving(finding, anchor));
        findingIds.add(finding.getId());
        return finding;
    }

    private void seedFindingWithTwoAnchors(TextVersion version) {
        Finding finding = seedFindingWithAnchor(version, PARAGRAPH_ID, "KRaft", FindingType.STYLE,
                FindingSeverity.ADVISORY, FindingStatus.OPEN);
        DocumentTextIndex index = checkInputService.indexTextVersion(version);
        TextBlock heading = index.blocks().stream()
                .filter(b -> b.blockId().equals(HEADING_ID))
                .map(b -> new TextBlock(b.blockId(), b.type(), b.text()))
                .findFirst()
                .orElseThrow();
        int start = heading.text().indexOf("Kafka");
        ResolvedAnchor resolved = AnchorResolver.resolveByOffsets(
                new AnchorDraft.ByOffsets(HEADING_ID, start, start + "Kafka".length()),
                Map.of(HEADING_ID, heading));
        Anchor anchor = dataManager.create(Anchor.class);
        anchor.setFinding(finding);
        anchor.setOffice(version.getOffice());
        anchor.setTextVersion(version);
        anchor.setBlockId(resolved.blockId());
        anchor.setStartOffset(resolved.startOffset());
        anchor.setEndOffset(resolved.endOffset());
        anchor.setQuote(resolved.quote());
        anchor.setStatus(AnchorStatus.EXACT);
        dataManager.save(anchor);
    }

    private void seedWholeDocumentFinding(TextVersion version, boolean placeNotFound) {
        Finding finding = dataManager.create(Finding.class);
        finding.setArticle(version.getArticle());
        finding.setOffice(version.getOffice());
        finding.setType(FindingType.STYLE);
        finding.setSeverity(FindingSeverity.ADVISORY);
        finding.setTitle(placeNotFound ? "Place not found" : "Whole document");
        finding.setAutoFix(false);
        finding.setStatus(FindingStatus.OPEN);
        finding.setNeedsRecheck(false);
        finding.setPlaceNotFound(placeNotFound);
        dataManager.save(finding);
        if (version.getCreatedDate() != null) {
            Finding reloaded = dataManager.load(Finding.class).id(finding.getId()).one();
            reloaded.setCreatedDate(version.getCreatedDate());
            dataManager.save(reloaded);
        }
        findingIds.add(finding.getId());
    }

    private void seedSource(Finding finding, SourceKind kind, String url, String title, String snippet) {
        Source source = dataManager.create(Source.class);
        source.setFinding(finding);
        source.setOffice(finding.getOffice());
        source.setKind(kind);
        source.setUrl(url);
        source.setTitle(title);
        source.setSnippet(snippet);
        dataManager.save(source);
    }

    private String loadExampleDocument() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/documents/document-example.json")) {
            assertThat(in).isNotNull();
            JsonNode doc = objectMapper.readTree(in);
            removeTopLevelBlock(doc, "b_f1a0000006");
            return objectMapper.writeValueAsString(doc);
        }
    }

    private void setBlockPlainText(JsonNode doc, String blockId, String plainText) {
        ObjectNode block = (ObjectNode) findTopLevelBlock(doc, blockId);
        ArrayNode inline = objectMapper.createArrayNode();
        inline.addObject().put("type", "text").put("text", plainText);
        block.set("content", inline);
    }

    private static void removeTopLevelBlock(JsonNode doc, String blockId) {
        ArrayNode content = (ArrayNode) doc.get("content");
        Iterator<JsonNode> it = content.iterator();
        while (it.hasNext()) {
            JsonNode node = it.next();
            JsonNode attrs = node.get("attrs");
            if (attrs != null && blockId.equals(attrs.path("blockId").asString(null))) {
                it.remove();
                return;
            }
        }
        throw new IllegalArgumentException("Block not found: " + blockId);
    }

    private static JsonNode findTopLevelBlock(JsonNode doc, String blockId) {
        ArrayNode content = (ArrayNode) doc.get("content");
        for (JsonNode node : content) {
            JsonNode attrs = node.get("attrs");
            if (attrs != null && blockId.equals(attrs.path("blockId").asString(null))) {
                return node;
            }
        }
        throw new IllegalArgumentException("Block not found: " + blockId);
    }

    protected UUID createArticleViaApi(String token, String title) throws Exception {
        return createArticleInOffice(token, memberOffice, title);
    }

    protected UUID createArticleInOffice(String token, EditorialOffice office, String title) throws Exception {
        String body = """
                {"office":"%s","title":%s,"source":"paste","text":"body"}
                """.formatted(office.getId(), objectMapper.writeValueAsString(title));
        HttpResponse<String> response = client.postJson("/api/v1/articles", token, body);
        assertThat(response.statusCode()).isEqualTo(201);
        UUID id = UUID.fromString(objectMapper.readTree(response.body()).path("id").asString());
        articleIds.add(id);
        return id;
    }

    private User createEditorApiUser(String prefix) {
        User user = createApiUser(prefix);
        assignRole(user.getUsername(), EditorRole.CODE, RoleAssignmentRoleType.RESOURCE);
        return user;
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

    private Membership createMembership(User user, EditorialOffice office, MembershipRole role, boolean active) {
        Membership membership = dataManager.create(Membership.class);
        membership.setUser(user);
        membership.setOffice(office);
        membership.setRole(role);
        membership.setActive(active);
        return dataManager.save(membership);
    }

    private void removeArticle(UUID articleId) {
        dataManager.load(com.digitilius.editoriallab.entity.Discussion.class)
                .query("select d from editlab_Discussion d where d.article.id = :articleId")
                .parameter("articleId", articleId)
                .list()
                .forEach(this::removeIgnoringMembershipRule);
        dataManager.load(Source.class)
                .query("select s from editlab_Source s where s.finding.article.id = :articleId")
                .parameter("articleId", articleId)
                .list()
                .forEach(this::removeIgnoringMembershipRule);
        dataManager.load(Anchor.class)
                .query("select a from editlab_Anchor a where a.finding.article.id = :articleId")
                .parameter("articleId", articleId)
                .list()
                .forEach(this::removeIgnoringMembershipRule);
        dataManager.load(Finding.class)
                .query("select f from editlab_Finding f where f.article.id = :articleId")
                .parameter("articleId", articleId)
                .list()
                .forEach(this::removeIgnoringMembershipRule);
        dataManager.load(CheckRun.class)
                .query("select r from editlab_CheckRun r where r.article.id = :articleId")
                .parameter("articleId", articleId)
                .list()
                .forEach(this::removeIgnoringMembershipRule);
        dataManager.load(Article.class).id(articleId).optional().ifPresent(article -> {
            article.setCurrentVersion(null);
            dataManager.save(article);
        });
        dataManager.load(TextVersion.class)
                .query("select v from editlab_TextVersion v where v.article.id = :articleId")
                .parameter("articleId", articleId)
                .list()
                .forEach(this::removeIgnoringMembershipRule);
        dataManager.load(Article.class).id(articleId).optional()
                .ifPresent(this::removeIgnoringMembershipRule);
    }

    protected void removeOfficeArtifacts(EditorialOffice office) {
        dataManager.load(com.digitilius.editoriallab.entity.EditorialMemory.class)
                .query("select m from editlab_EditorialMemory m where m.office.id = :officeId")
                .parameter("officeId", office.getId())
                .list()
                .forEach(this::removeIgnoringMembershipRule);
        dataManager.load(Article.class)
                .query("select a from editlab_Article a where a.office.id = :officeId")
                .parameter("officeId", office.getId())
                .list()
                .forEach(article -> {
                    articleIds.add(article.getId());
                    removeArticle(article.getId());
                });
    }

    private void removeIgnoringMembershipRule(Object entity) {
        if (entity instanceof EditorialOffice officeEntity) {
            dataManager.load(EditorialOffice.class)
                    .id(officeEntity.getId())
                    .optional()
                    .ifPresent(loaded -> dataManager.save(new SaveContext()
                            .removing(loaded)
                            .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
            return;
        }
        try {
            dataManager.save(new SaveContext()
                    .removing(entity)
                    .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
        } catch (RuntimeException ignored) {
            // Entity may already be gone.
        }
    }

    @FunctionalInterface
    interface DocumentMutator {
        void mutate(JsonNode doc);
    }
}