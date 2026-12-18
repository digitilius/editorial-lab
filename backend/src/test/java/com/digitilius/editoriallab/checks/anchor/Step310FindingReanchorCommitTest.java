// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.anchor;

import com.digitilius.editoriallab.checks.input.CheckInputService;
import com.digitilius.editoriallab.checks.model.TextBlock;
import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.document.DocumentTextIndex;
import com.digitilius.editoriallab.document.NormalizedDocument;
import com.digitilius.editoriallab.entity.Anchor;
import com.digitilius.editoriallab.entity.AnchorStatus;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.BasicEntity;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingStatus;
import com.digitilius.editoriallab.entity.FindingType;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.VersionReason;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.security.OwnArticlesRole;
import com.digitilius.editoriallab.service.ArticleService;
import com.digitilius.editoriallab.service.DraftService;
import com.digitilius.editoriallab.service.VersionService;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.security.SystemAuthenticator;
import io.jmix.data.PersistenceHints;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class Step310FindingReanchorCommitTest {

    static final String PARAGRAPH_ID = "b_p1a0000002";
    static final String HEADING_ID = "b_h1a0000001";

    @Autowired
    DataManager dataManager;

    @Autowired
    SystemAuthenticator systemAuthenticator;

    @Autowired
    ArticleService articleService;

    @Autowired
    DraftService draftService;

    @Autowired
    VersionService versionService;

    @Autowired
    DocumentProcessor documentProcessor;

    @Autowired
    CheckInputService checkInputService;

    @Autowired
    ObjectMapper objectMapper;

    final List<Object> toRemove = new ArrayList<>();

    EditorialOffice office;
    User author;
    Membership membershipAuthor;

    @BeforeEach
    void setUp() {
        office = saveOffice("reanchor");
        author = saveUser("reanchor-author");
        membershipAuthor = saveMembership(author, office, MembershipRole.AUTHOR);
        grantMemberRoles(author);
    }

    @Test
    void secondCommitCopiesAnchorsWithoutMutatingPriorVersion() throws Exception {
        CommittedFixture fx = commitExampleDocument();
        Finding finding = saveOpenFinding(fx.v1(), PARAGRAPH_ID, "3.7");
        int v1AnchorCount = countAnchorsOnVersion(fx.v1().getId());

        fx = fx.commitModified(doc -> setBlockPlainText(doc, PARAGRAPH_ID, "В версии 9.9 появился KRaft."));

        assertThat(countAnchorsOnVersion(fx.v1().getId())).isEqualTo(v1AnchorCount);
        List<Anchor> v2Anchors = anchorsOnVersion(fx.v2().getId());
        assertThat(v2Anchors).hasSize(1);
        assertThat(v2Anchors.getFirst().getFinding().getId()).isEqualTo(finding.getId());
    }

    @Test
    void exactMatchLeavesNeedsRecheckFalse() throws Exception {
        CommittedFixture fx = commitExampleDocument();
        Finding finding = saveOpenFinding(fx.v1(), PARAGRAPH_ID, "KRaft");

        fx = fx.commitModified(doc -> setBlockPlainText(doc, HEADING_ID, "Новый заголовок"));

        Finding reloaded = reloadFinding(finding.getId());
        assertThat(reloaded.getNeedsRecheck()).isFalse();
        assertThat(anchorsOnVersion(fx.v2().getId()).getFirst().getStatus()).isEqualTo(AnchorStatus.EXACT);
    }

    @Test
    void relocatedDoesNotSetNeedsRecheck() throws Exception {
        CommittedFixture fx = commitExampleDocument();
        Finding finding = saveOpenFinding(fx.v1(), PARAGRAPH_ID, "3.7");

        fx = fx.commitModified(
                doc -> setBlockPlainText(doc, PARAGRAPH_ID, "Версии 3.7 без лишних слов про KRaft."));

        Finding reloaded = reloadFinding(finding.getId());
        assertThat(reloaded.getNeedsRecheck()).isFalse();
        assertThat(anchorsOnVersion(fx.v2().getId()).getFirst().getStatus()).isEqualTo(AnchorStatus.RELOCATED);
    }

    @Test
    void deletedBlockMarksFindingOutdated() throws Exception {
        CommittedFixture fx = commitExampleDocument();
        Finding finding = saveOpenFinding(fx.v1(), PARAGRAPH_ID, "KRaft");

        fx = fx.commitModified(doc -> removeTopLevelBlock(doc, PARAGRAPH_ID));

        Finding reloaded = reloadFinding(finding.getId());
        assertThat(reloaded.getStatus()).isEqualTo(FindingStatus.OUTDATED);
        assertThat(reloaded.getNeedsRecheck()).isFalse();
        assertThat(anchorsOnVersion(fx.v2().getId()).getFirst().getStatus()).isEqualTo(AnchorStatus.LOST);
    }

    @Test
    void lostQuoteSetsNeedsRecheck() throws Exception {
        CommittedFixture fx = commitExampleDocument();
        Finding finding = saveOpenFinding(fx.v1(), PARAGRAPH_ID, "KRaft");

        fx = fx.commitModified(doc -> setBlockPlainText(doc, PARAGRAPH_ID, "В версии 3.7 появился ZooKeeper."));

        Finding reloaded = reloadFinding(finding.getId());
        assertThat(reloaded.getStatus()).isEqualTo(FindingStatus.OPEN);
        assertThat(reloaded.getNeedsRecheck()).isTrue();
        assertThat(anchorsOnVersion(fx.v2().getId()).getFirst().getStatus()).isEqualTo(AnchorStatus.LOST);
    }

    @Test
    void resolvedFindingKeepsDecisionState() throws Exception {
        CommittedFixture fx = commitExampleDocument();
        Finding finding = saveFinding(fx.v1(), PARAGRAPH_ID, "KRaft", FindingStatus.ACCEPTED, false);

        fx = fx.commitModified(doc -> setBlockPlainText(doc, PARAGRAPH_ID, "В версии 3.7 появился Other."));

        Finding reloaded = reloadFinding(finding.getId());
        assertThat(reloaded.getStatus()).isEqualTo(FindingStatus.ACCEPTED);
        assertThat(reloaded.getNeedsRecheck()).isFalse();
        assertThat(anchorsOnVersion(fx.v2().getId())).hasSize(1);
    }

    @Test
    void multiAnchorPartialLossKeepsOpenWithNeedsRecheck() throws Exception {
        CommittedFixture fx = commitExampleDocument();
        Finding finding = saveFindingWithTwoAnchors(fx.v1());

        fx = fx.commitModified(doc -> removeTopLevelBlock(doc, HEADING_ID));

        Finding reloaded = reloadFinding(finding.getId());
        assertThat(reloaded.getStatus()).isEqualTo(FindingStatus.OPEN);
        assertThat(reloaded.getNeedsRecheck()).isTrue();
        Map<AnchorStatus, Long> statuses = anchorsOnVersion(fx.v2().getId()).stream()
                .collect(Collectors.groupingBy(Anchor::getStatus, Collectors.counting()));
        assertThat(statuses).containsEntry(AnchorStatus.LOST, 1L).containsEntry(AnchorStatus.EXACT, 1L);
    }

    @Test
    void wholeDocumentFindingUnchangedOnCommit() throws Exception {
        CommittedFixture fx = commitExampleDocument();
        Finding finding = saveFindingWithoutAnchors(fx.v1());

        fx = fx.commitModified(doc -> setBlockPlainText(doc, PARAGRAPH_ID, "Совсем другой текст."));

        Finding reloaded = reloadFinding(finding.getId());
        assertThat(reloaded.getNeedsRecheck()).isFalse();
        assertThat(anchorsOnVersion(fx.v2().getId())).isEmpty();
    }

    @Test
    void authorMemberCanCommitWithReanchor() throws Exception {
        CommittedFixture fx = commitExampleDocument();
        saveOpenFinding(fx.v1(), PARAGRAPH_ID, "KRaft");

        fx = fx.commitModified(doc -> setBlockPlainText(doc, HEADING_ID, "Заголовок автора"));
        assertThat(anchorsOnVersion(fx.v2().getId())).hasSize(1);
    }

    @AfterEach
    void tearDown() {
        deleteFindingsForOffice();
        TestEventCleanup.prepareOfficeTeardownFromObjects(dataManager, toRemove);
        for (int i = toRemove.size() - 1; i >= 0; i--) {
            removeIgnoringVersion(toRemove.get(i));
        }
    }

    private CommittedFixture commitExampleDocument() throws IOException {
        Article article = runAs(author, () -> articleService.create(
                office.getId(), "Reanchor article", ArticleSource.PASTE, null, null, "seed"));
        toRemove.add(article);
        String json = documentProcessor.normalize(loadExampleDocument()).json();
        runAs(author, () -> draftService.save(article.getId(), 0, json));
        TextVersion v1 = runAs(author, () -> versionService.commit(
                article.getId(), VersionReason.MANUAL, null, null, null));
        toRemove.add(v1);
        return new CommittedFixture(article, v1);
    }

    private Finding saveOpenFinding(TextVersion version, String blockId, String quoteSubstring) {
        return saveFinding(version, blockId, quoteSubstring, FindingStatus.OPEN, false);
    }

    private Finding saveFinding(
            TextVersion version, String blockId, String quoteSubstring, FindingStatus status, boolean needsRecheck) {
        DocumentTextIndex index = checkInputService.indexTextVersion(version);
        TextBlock block = index.blocks().stream()
                .filter(b -> b.blockId().equals(blockId))
                .map(b -> new TextBlock(b.blockId(), b.type(), b.text()))
                .findFirst()
                .orElseThrow();
        int start = block.text().indexOf(quoteSubstring);
        assertThat(start).isGreaterThanOrEqualTo(0);
        ResolvedAnchor resolved = AnchorResolver.resolveByOffsets(
                new com.digitilius.editoriallab.checks.model.AnchorDraft.ByOffsets(
                        blockId, start, start + quoteSubstring.length()),
                Map.of(blockId, block));

        Finding finding = dataManager.create(Finding.class);
        finding.setArticle(version.getArticle());
        finding.setOffice(version.getOffice());
        finding.setType(FindingType.STYLE);
        finding.setSeverity(FindingSeverity.ADVISORY);
        finding.setTitle("Finding");
        finding.setAutoFix(false);
        finding.setStatus(status);
        finding.setNeedsRecheck(needsRecheck);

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
        toRemove.add(finding);
        toRemove.add(anchor);
        return finding;
    }

    private Finding saveFindingWithTwoAnchors(TextVersion version) {
        Finding finding = saveOpenFinding(version, PARAGRAPH_ID, "KRaft");
        DocumentTextIndex index = checkInputService.indexTextVersion(version);
        TextBlock heading = index.blocks().stream()
                .filter(b -> b.blockId().equals(HEADING_ID))
                .map(b -> new TextBlock(b.blockId(), b.type(), b.text()))
                .findFirst()
                .orElseThrow();
        int start = heading.text().indexOf("Kafka");
        ResolvedAnchor resolved = AnchorResolver.resolveByOffsets(
                new com.digitilius.editoriallab.checks.model.AnchorDraft.ByOffsets(
                        HEADING_ID, start, start + "Kafka".length()),
                Map.of(HEADING_ID, heading));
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
        dataManager.save(anchor);
        toRemove.add(anchor);
        return finding;
    }

    private Finding saveFindingWithoutAnchors(TextVersion version) {
        Finding finding = dataManager.create(Finding.class);
        finding.setArticle(version.getArticle());
        finding.setOffice(version.getOffice());
        finding.setType(FindingType.STYLE);
        finding.setSeverity(FindingSeverity.ADVISORY);
        finding.setTitle("Whole doc");
        finding.setAutoFix(false);
        finding.setStatus(FindingStatus.OPEN);
        finding.setNeedsRecheck(false);
        finding.setPlaceNotFound(true);
        dataManager.save(finding);
        toRemove.add(finding);
        return finding;
    }

    private Finding reloadFinding(UUID id) {
        return dataManager.load(Finding.class).id(id).one();
    }

    private int countAnchorsOnVersion(UUID versionId) {
        return anchorsOnVersion(versionId).size();
    }

    private List<Anchor> anchorsOnVersion(UUID versionId) {
        return dataManager.load(Anchor.class)
                .query("select a from editlab_Anchor a where a.textVersion.id = :versionId")
                .parameter("versionId", versionId)
                .list();
    }

    private String loadExampleDocument() throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/documents/document-example.json")) {
            assertThat(in).isNotNull();
            JsonNode doc = objectMapper.readTree(in);
            removeTopLevelBlock(doc, "b_f1a0000006");
            return objectMapper.writeValueAsString(doc);
        }
    }

    private JsonNode parse(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception e) {
            throw new RuntimeException(e);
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

    private EditorialOffice saveOffice(String suffix) {
        EditorialOffice created = dataManager.create(EditorialOffice.class);
        created.setName("Reanchor " + suffix);
        created.setSlug("reanchor-" + suffix + "-" + System.nanoTime());
        created = dataManager.save(created);
        toRemove.add(created);
        return created;
    }

    private User saveUser(String prefix) {
        User user = dataManager.create(User.class);
        user.setUsername(prefix + "-" + System.nanoTime());
        User saved = dataManager.save(user);
        toRemove.add(saved);
        return saved;
    }

    private Membership saveMembership(User user, EditorialOffice officeRef, MembershipRole role) {
        Membership membership = dataManager.create(Membership.class);
        membership.setUser(user);
        membership.setOffice(officeRef);
        membership.setRole(role);
        membership.setActive(true);
        Membership saved = dataManager.save(membership);
        toRemove.add(saved);
        return saved;
    }

    private void grantMemberRoles(User user) {
        assignRole(user, MemberRole.CODE, RoleAssignmentRoleType.RESOURCE);
        assignRole(user, IsolationRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
        assignRole(user, OwnArticlesRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
    }

    private void assignRole(User user, String roleCode, String roleType) {
        RoleAssignmentEntity assignment = dataManager.create(RoleAssignmentEntity.class);
        assignment.setUsername(user.getUsername());
        assignment.setRoleCode(roleCode);
        assignment.setRoleType(roleType);
        toRemove.add(dataManager.save(assignment));
    }

    private <T> T runAs(User user, java.util.function.Supplier<T> action) {
        return systemAuthenticator.withUser(user.getUsername(), action::get);
    }

    private void deleteFindingsForOffice() {
        List<Finding> findings = dataManager.load(Finding.class)
                .query("select f from editlab_Finding f where f.office.id = :officeId")
                .parameter("officeId", office.getId())
                .list();
        if (findings.isEmpty()) {
            return;
        }
        List<UUID> ids = findings.stream().map(Finding::getId).toList();
        List<Anchor> anchors = dataManager.load(Anchor.class)
                .query("select a from editlab_Anchor a where a.finding.id in :ids")
                .parameter("ids", ids)
                .list();
        dataManager.save(new SaveContext()
                .removing(anchors)
                .removing(findings)
                .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
    }

    private void removeIgnoringVersion(Object entity) {
        if (!(entity instanceof BasicEntity basic) || basic.getId() == null) {
            return;
        }
        try {
            if (entity instanceof Article article) {
                dataManager.load(Article.class).id(article.getId()).optional().ifPresent(loaded -> {
                    if (loaded.getCurrentVersion() != null) {
                        loaded.setCurrentVersion(null);
                        dataManager.save(loaded);
                    }
                    dataManager.load(TextVersion.class)
                            .query("select tv from editlab_TextVersion tv where tv.article.id = :articleId")
                            .parameter("articleId", loaded.getId())
                            .list()
                            .forEach(tv -> dataManager.save(new SaveContext()
                                    .removing(tv)
                                    .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
                });
            }
            dataManager.load(entity.getClass()).id(basic.getId()).optional()
                    .ifPresent(loaded -> dataManager.save(new SaveContext()
                            .removing(loaded)
                            .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
        } catch (RuntimeException ignored) {
            // Entity may already have been removed.
        }
    }

    private final class CommittedFixture {
        final Article article;
        final TextVersion v1;
        TextVersion v2;

        CommittedFixture(Article article, TextVersion v1) {
            this.article = article;
            this.v1 = v1;
        }

        CommittedFixture commitModified(DocumentMutator mutator) throws IOException {
            JsonNode doc = parse(loadExampleDocument());
            mutator.mutate(doc);
            NormalizedDocument normalized = documentProcessor.normalize(writeJson(doc));
            int revision = runAs(author, () -> {
                Article loaded = dataManager.load(Article.class).id(article.getId()).one();
                return loaded.getDraftRevision() == null ? 0 : loaded.getDraftRevision();
            });
            runAs(author, () -> draftService.save(article.getId(), revision, normalized.json()));
            v2 = runAs(author, () -> versionService.commit(
                    article.getId(), VersionReason.MANUAL, null, null, null));
            toRemove.add(v2);
            return this;
        }

        TextVersion v1() {
            return v1;
        }

        TextVersion v2() {
            return v2;
        }
    }

    @FunctionalInterface
    interface DocumentMutator {
        void mutate(JsonNode doc);
    }

    private String writeJson(JsonNode node) {
        try {
            return objectMapper.writeValueAsString(node);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}