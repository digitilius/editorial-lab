// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.document.PastePlainTextConverter;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.AuthorKind;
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
import io.jmix.core.SaveContext;
import io.jmix.core.security.SystemAuthenticator;
import io.jmix.data.PersistenceHints;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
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

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class VersionServiceTest {

    private static final Pattern SHA256_HEX = Pattern.compile("^[0-9a-f]{64}$");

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
    ObjectMapper objectMapper;

    final List<Object> toRemove = new ArrayList<>();

    EditorialOffice office;
    User author;
    User editor;
    User outsider;
    Membership membershipAuthor;
    Membership membershipEditor;
    Membership membershipOutsider;

    @BeforeEach
    void setUp() {
        office = saveOffice("version");
        author = saveUser("version-author");
        editor = saveUser("version-editor");
        outsider = saveUser("version-outsider");

        membershipAuthor = saveMembership(author, office, MembershipRole.AUTHOR);
        membershipEditor = saveMembership(editor, office, MembershipRole.EDITOR);
        EditorialOffice otherOffice = saveOffice("foreign");
        membershipOutsider = saveMembership(outsider, otherOffice, MembershipRole.AUTHOR);

        grantMemberRoles(author);
        grantEditorRoles(editor);
        grantMemberRoles(outsider);
    }

    @Test
    void twoCommitsProduceSequentialVersionsWithHashAndClearsDirtyFlag() {
        Article article = createArticle("alpha\n\nbeta");
        toRemove.add(article);

        TextVersion v1 = runAs(author, () -> versionService.commit(
                article.getId(), VersionReason.MANUAL, null, null, " first "));
        String hash1 = v1.getHash();
        assertThat(v1.getNumber()).isEqualTo(1);
        assertThat(hash1).matches(SHA256_HEX);

        runAs(author, () -> draftService.save(
                article.getId(), 0, PastePlainTextConverter.fromPlainText(objectMapper, "alpha\n\ngamma")));

        TextVersion v2 = runAs(author, () -> versionService.commit(
                article.getId(), VersionReason.MANUAL, null, null, null));
        assertThat(v2.getNumber()).isEqualTo(2);
        assertThat(v2.getHash()).matches(SHA256_HEX).isNotEqualTo(hash1);

        Article reloaded = runAs(author, () -> dataManager.load(Article.class).id(article.getId()).one());
        assertThat(reloaded.getCurrentVersion().getId()).isEqualTo(v2.getId());
        assertThat(reloaded.getWorkingDraftDirty()).isFalse();
    }

    @Test
    void identicalDocumentsProduceIdenticalHashes() {
        Article article = createArticle("same text");
        toRemove.add(article);

        TextVersion v1 = runAs(author, () -> versionService.commit(
                article.getId(), VersionReason.MANUAL, null, null, null));
        runAs(author, () -> draftService.save(article.getId(), 0, v1.getDocument()));
        TextVersion v2 = runAs(author, () -> versionService.commit(
                article.getId(), VersionReason.MANUAL, null, null, null));

        assertThat(v2.getHash()).isEqualTo(v1.getHash());
    }

    @Test
    void updatingVersionFails() {
        Article article = createArticle("immutable");
        toRemove.add(article);

        TextVersion version = runAs(author, () -> versionService.commit(
                article.getId(), VersionReason.MANUAL, null, null, null));
        toRemove.add(version);

        assertThatThrownBy(() -> {
            TextVersion loaded = dataManager.load(TextVersion.class).id(version.getId()).one();
            loaded.setComment("changed");
            dataManager.save(loaded);
        }).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void deletingVersionFails() {
        Article article = createArticle("immutable-delete");
        toRemove.add(article);

        TextVersion version = runAs(author, () -> versionService.commit(
                article.getId(), VersionReason.MANUAL, null, null, null));
        UUID versionId = version.getId();

        Article loadedArticle = dataManager.load(Article.class).id(article.getId()).one();
        loadedArticle.setCurrentVersion(null);
        dataManager.save(loadedArticle);

        assertThatThrownBy(() -> {
            TextVersion loaded = dataManager.load(TextVersion.class).id(versionId).one();
            dataManager.remove(loaded);
        }).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void diffReportsBlockChangesWithAuthorKind() {
        Article article = createArticle("one\n\ntwo\n\nthree");
        toRemove.add(article);

        TextVersion fromVersion = runAs(author, () -> versionService.commit(
                article.getId(), VersionReason.MANUAL, null, null, null));

        JsonNode fromDoc = parse(fromVersion.getDocument());
        List<String> originalTopIds = topLevelParagraphIds(fromDoc);
        assertThat(originalTopIds).hasSize(3);

        String idOne = originalTopIds.get(0);
        String idTwo = originalTopIds.get(1);
        String idThree = originalTopIds.get(2);

        ObjectNode toDoc = (ObjectNode) fromDoc.deepCopy();
        ArrayNode content = (ArrayNode) toDoc.get("content");
        content.remove(1);
        setParagraphText(paragraphAt(content, 0), "one edited");
        ObjectNode added = content.addObject();
        added.put("type", "paragraph");
        ObjectNode attrs = added.putObject("attrs");
        attrs.put("blockId", "b_testadd0ab");
        added.putArray("content").addObject().put("type", "text").put("text", "four");

        runAs(author, () -> draftService.save(article.getId(), 0, writeJson(toDoc)));
        TextVersion toVersion = runAs(author, () -> versionService.commit(
                article.getId(), VersionReason.MANUAL, null, null, null));

        VersionDiffResult diff = runAs(author, () -> versionService.diff(fromVersion.getId(), toVersion.getId()));
        assertThat(diff.from()).isEqualTo(fromVersion.getId());
        assertThat(diff.to()).isEqualTo(toVersion.getId());

        var byId = diff.blocks().stream()
                .collect(java.util.stream.Collectors.toMap(
                        VersionDiffResult.BlockChange::blockId,
                        b -> b,
                        (a, b) -> a,
                        java.util.LinkedHashMap::new));

        assertThat(byId.get(idOne).change()).isEqualTo(VersionDiffResult.Change.CHANGED);
        assertThat(byId.get(idOne).authorKind()).isEqualTo(AuthorKind.HUMAN);

        assertThat(byId.get(idTwo).change()).isEqualTo(VersionDiffResult.Change.REMOVED);
        assertThat(byId.get(idTwo).authorKind()).isNull();

        assertThat(byId.get(idThree).change()).isEqualTo(VersionDiffResult.Change.UNCHANGED);
        assertThat(byId.get(idThree).authorKind()).isNull();

        assertThat(byId.get("b_testadd0ab").change()).isEqualTo(VersionDiffResult.Change.ADDED);
        assertThat(byId.get("b_testadd0ab").authorKind()).isEqualTo(AuthorKind.HUMAN);
    }

    @Test
    void versionsOfDifferentArticlesCannotBeCompared() {
        Article articleA = createArticle("A");
        Article articleB = runAs(editor, () -> articleService.create(
                office.getId(), "B", ArticleSource.WRITER, null, null, "B text"));
        toRemove.add(articleA);
        toRemove.add(articleB);

        TextVersion vA = runAs(author, () -> versionService.commit(
                articleA.getId(), VersionReason.MANUAL, null, null, null));
        TextVersion vB = runAs(editor, () -> versionService.commit(
                articleB.getId(), VersionReason.MANUAL, null, null, null));

        assertThatThrownBy(() -> runAs(editor, () -> versionService.diff(vA.getId(), vB.getId())))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void nonAssigneeCannotCommit() {
        Article article = createArticle("assignee-only");
        toRemove.add(article);

        assertThatThrownBy(() -> runAs(editor, () -> versionService.commit(
                article.getId(), VersionReason.MANUAL, null, null, null)))
                .isInstanceOf(DraftConflictException.class)
                .extracting(e -> ((DraftConflictException) e).getReason())
                .isEqualTo(DraftConflictException.Reason.NOT_ASSIGNEE);
    }

    @Test
    void handoverWithoutMembershipsFails() {
        Article article = createArticle("handover");
        toRemove.add(article);

        assertThatThrownBy(() -> runAs(author, () -> versionService.commit(
                article.getId(), VersionReason.HANDOVER, null, null, null)))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> runAs(author, () -> versionService.commit(
                article.getId(),
                VersionReason.HANDOVER,
                membershipAuthor.getId(),
                membershipOutsider.getId(),
                null)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.prepareOfficeTeardownFromObjects(dataManager, toRemove);
        for (int i = toRemove.size() - 1; i >= 0; i--) {
            removeIgnoringLastEditorRule(toRemove.get(i));
        }
    }

    private Article createArticle(String text) {
        return runAs(author, () -> articleService.create(
                office.getId(), "Article", ArticleSource.PASTE, null, null, text));
    }

    private EditorialOffice saveOffice(String suffix) {
        EditorialOffice created = dataManager.create(EditorialOffice.class);
        created.setName("Version svc " + suffix);
        created.setSlug("version-svc-" + suffix + "-" + System.nanoTime());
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

    private String writeJson(JsonNode node) {
        try {
            return objectMapper.writeValueAsString(node);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static List<String> topLevelParagraphIds(JsonNode docRoot) {
        List<String> ids = new ArrayList<>();
        JsonNode content = docRoot.get("content");
        if (content != null && content.isArray()) {
            for (JsonNode block : content) {
                JsonNode attrs = block.get("attrs");
                if (attrs != null && attrs.has("blockId")) {
                    ids.add(attrs.get("blockId").asString());
                }
            }
        }
        return ids;
    }

    private void setParagraphText(JsonNode paragraph, String text) {
        ObjectNode p = (ObjectNode) paragraph;
        ArrayNode inline = objectMapper.createArrayNode();
        inline.addObject().put("type", "text").put("text", text);
        p.set("content", inline);
    }

    private static JsonNode paragraphAt(ArrayNode content, int index) {
        return content.get(index);
    }

    private void removeIgnoringLastEditorRule(Object entity) {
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
                            .forEach(this::removeWithSkippedEntityChangedEvent);
                });
            }
            dataManager.load(entity.getClass()).id(basic.getId()).optional()
                    .ifPresent(this::removeWithSkippedEntityChangedEvent);
        } catch (RuntimeException ignored) {
            // Entity may already have been removed.
        }
    }

    private void removeWithSkippedEntityChangedEvent(Object loaded) {
        dataManager.save(new SaveContext()
                .removing(loaded)
                .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
    }
}