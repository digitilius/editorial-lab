// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.document.PastePlainTextConverter;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.BasicEntity;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.VersionReason;
import com.digitilius.editoriallab.security.EditorRole;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.security.OwnArticlesRole;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.data.PersistenceHints;
import io.jmix.core.SaveContext;
import io.jmix.core.security.SystemAuthenticator;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class ArticleDraftServicesTest {

    private static final Pattern BLOCK_ID = Pattern.compile("^b_[0-9a-z]{10}$");
    private static final String SAMPLE_HASH = "a".repeat(64);

    @Autowired
    DataManager dataManager;

    @Autowired
    SystemAuthenticator systemAuthenticator;

    @Autowired
    ArticleService articleService;

    @Autowired
    DraftService draftService;

    @Autowired
    DocumentProcessor documentProcessor;

    @Autowired
    ObjectMapper objectMapper;

    final List<Object> toRemove = new ArrayList<>();

    EditorialOffice officeOne;
    EditorialOffice officeTwo;
    User authorA;
    User authorB;
    User editor;
    User outsider;
    Membership membershipA;
    Membership membershipB;
    Membership membershipEditor;
    Membership membershipOutsider;

    @BeforeEach
    void setUp() {
        officeOne = saveOffice("one");
        officeTwo = saveOffice("two");

        authorA = saveUser("author-a");
        authorB = saveUser("author-b");
        editor = saveUser("editor");
        outsider = saveUser("outsider");

        membershipA = saveMembership(authorA, officeOne, MembershipRole.AUTHOR);
        membershipB = saveMembership(authorB, officeOne, MembershipRole.AUTHOR);
        membershipEditor = saveMembership(editor, officeOne, MembershipRole.EDITOR);
        membershipOutsider = saveMembership(outsider, officeTwo, MembershipRole.AUTHOR);

        grantMemberRoles(authorA);
        grantMemberRoles(authorB);
        grantEditorRoles(editor);
        grantMemberRoles(outsider);
    }

    @Test
    void createInOfficeWithoutMembershipFails() {
        User stranger = saveUser("stranger");
        grantMemberRoles(stranger);

        assertThatThrownBy(() -> runAs(stranger, () -> articleService.create(
                officeOne.getId(),
                "Forbidden",
                ArticleSource.WRITER,
                null,
                null,
                null)))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void pasteTextBecomesParagraphsWithHardBreaksAndValidBlockIds() {
        Article article = runAs(authorA, () -> articleService.create(
                officeOne.getId(),
                "Paste test",
                ArticleSource.PASTE,
                null,
                null,
                "line1\nline2\n\nsecond para"));

        JsonNode doc = parse(article.getWorkingDraft());
        assertThat(doc.get("content")).hasSize(2);
        assertThat(doc.get("content").get(0).get("content")).hasSize(3);
        assertThat(doc.get("content").get(0).get("content").get(1).get("type").asString())
                .isEqualTo("hardBreak");
        collectBlockIds(doc).forEach(id -> assertThat(id).matches(BLOCK_ID));
        toRemove.add(article);
    }

    @Test
    void saveWithStaleRevisionFails() {
        Article article = runAs(authorA, () -> articleService.create(
                officeOne.getId(),
                "Stale",
                ArticleSource.WRITER,
                null,
                null,
                null));
        toRemove.add(article);

        String doc = PastePlainTextConverter.emptyDocumentJson(objectMapper);
        runAs(authorA, () -> draftService.save(article.getId(), 0, doc));

        assertThatThrownBy(() -> runAs(authorA, () -> draftService.save(article.getId(), 0, doc)))
                .isInstanceOf(DraftConflictException.class)
                .extracting(e -> ((DraftConflictException) e).getReason())
                .isEqualTo(DraftConflictException.Reason.STALE_REVISION);
    }

    @Test
    void saveByNonAssigneeFails() {
        Article article = runAs(authorA, () -> articleService.create(
                officeOne.getId(),
                "Assignee",
                ArticleSource.WRITER,
                null,
                null,
                null));
        toRemove.add(article);

        String doc = PastePlainTextConverter.emptyDocumentJson(objectMapper);
        // The office editor sees the article but is not its assignee.
        assertThatThrownBy(() -> runAs(editor, () -> draftService.save(article.getId(), 0, doc)))
                .isInstanceOf(DraftConflictException.class)
                .extracting(e -> ((DraftConflictException) e).getReason())
                .isEqualTo(DraftConflictException.Reason.NOT_ASSIGNEE);
        // Another author of the same office does not see the article at all.
        assertThatThrownBy(() -> runAs(authorB, () -> draftService.save(article.getId(), 0, doc)))
                .isInstanceOf(ArticleNotFoundException.class);
    }

    @Test
    void successfulSaveIncrementsRevisionAndNormalizesIds() {
        Article article = runAs(authorA, () -> articleService.create(
                officeOne.getId(),
                "Save",
                ArticleSource.WRITER,
                null,
                null,
                null));
        toRemove.add(article);

        String raw = PastePlainTextConverter.fromPlainText(objectMapper, "Only text");
        DraftState state = runAs(authorA, () -> draftService.save(article.getId(), 0, raw));

        assertThat(state.draftRevision()).isEqualTo(1);
        assertThat(state.dirty()).isTrue();
        collectBlockIds(parse(state.documentJson())).forEach(id -> assertThat(id).matches(BLOCK_ID));
    }

    @Test
    void authorDoesNotSeeAnotherAuthorsArticleWhileEditorSeesBoth() {
        Article articleA = runAs(authorA, () -> articleService.create(
                officeOne.getId(), "A", ArticleSource.WRITER, null, null, null));
        Article articleB = runAs(authorB, () -> articleService.create(
                officeOne.getId(), "B", ArticleSource.WRITER, null, null, null));
        toRemove.add(articleA);
        toRemove.add(articleB);

        List<UUID> visibleToA = runAs(authorA, () -> dataManager.load(Article.class).all().list()).stream()
                .map(BasicEntity::getId)
                .toList();
        assertThat(visibleToA).contains(articleA.getId()).doesNotContain(articleB.getId());

        List<UUID> visibleToEditor = runAs(editor, () -> dataManager.load(Article.class).all().list()).stream()
                .map(BasicEntity::getId)
                .toList();
        assertThat(visibleToEditor).contains(articleA.getId(), articleB.getId());
    }

    @Test
    void userOfAnotherOfficeSeesNoArticlesFromForeignOffice() {
        Article foreign = runAs(authorA, () -> articleService.create(
                officeOne.getId(), "Foreign", ArticleSource.WRITER, null, null, null));
        toRemove.add(foreign);

        List<Article> visible = runAs(outsider, () -> dataManager.load(Article.class).all().list());
        assertThat(visible).isEmpty();
    }

    @Test
    void textVersionOfHiddenArticleIsHidden() {
        Article articleB = runAs(authorB, () -> articleService.create(
                officeOne.getId(), "Hidden", ArticleSource.WRITER, null, null, null));
        toRemove.add(articleB);

        TextVersion version = dataManager.create(TextVersion.class);
        version.setArticle(articleB);
        version.setOffice(officeOne);
        version.setNumber(1);
        version.setDocument("{\"type\":\"doc\"}");
        version.setPlainText("x");
        version.setHash(SAMPLE_HASH);
        version.setReason(VersionReason.MANUAL);
        version.setCommittedBy(membershipB);
        version = dataManager.save(version);
        toRemove.add(version);
        UUID versionId = version.getId();

        Optional<TextVersion> asAuthorA = runAs(authorA,
                () -> dataManager.load(TextVersion.class).id(versionId).optional());
        assertThat(asAuthorA).isEmpty();
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.prepareOfficeTeardownFromObjects(dataManager, toRemove);
        for (int i = toRemove.size() - 1; i >= 0; i--) {
            removeIgnoringLastEditorRule(toRemove.get(i));
        }
    }

    private EditorialOffice saveOffice(String suffix) {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Article svc " + suffix);
        office.setSlug("article-svc-" + suffix + "-" + System.nanoTime());
        office = dataManager.save(office);
        toRemove.add(office);
        return office;
    }

    private User saveUser(String prefix) {
        User user = dataManager.create(User.class);
        user.setUsername(prefix + "-" + System.nanoTime());
        User saved = dataManager.save(user);
        toRemove.add(saved);
        return saved;
    }

    private Membership saveMembership(User user, EditorialOffice office, MembershipRole role) {
        Membership membership = dataManager.create(Membership.class);
        membership.setUser(user);
        membership.setOffice(office);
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

    private void grantEditorRoles(User user) {
        grantMemberRoles(user);
        assignRole(user, EditorRole.CODE, RoleAssignmentRoleType.RESOURCE);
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

    private JsonNode parse(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static List<String> collectBlockIds(JsonNode root) {
        List<String> ids = new ArrayList<>();
        collectBlockIds(root, ids);
        return ids;
    }

    private void removeIgnoringLastEditorRule(Object entity) {
        if (!(entity instanceof BasicEntity basic) || basic.getId() == null) {
            return;
        }
        try {
            dataManager.load(entity.getClass()).id(basic.getId()).optional().ifPresent(loaded ->
                    dataManager.save(new SaveContext()
                            .removing(loaded)
                            .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
        } catch (RuntimeException ignored) {
            // Entity may already have been removed.
        }
    }

    private static void collectBlockIds(JsonNode node, List<String> ids) {
        if (node == null || !node.isObject()) {
            return;
        }
        JsonNode attrs = node.get("attrs");
        if (attrs != null && attrs.has("blockId")) {
            ids.add(attrs.get("blockId").asString());
        }
        JsonNode content = node.get("content");
        if (content != null && content.isArray()) {
            content.forEach(child -> collectBlockIds(child, ids));
        }
    }
}