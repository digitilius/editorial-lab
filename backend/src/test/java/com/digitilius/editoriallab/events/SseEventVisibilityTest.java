// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.events;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.security.EditorRole;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.security.OwnArticlesRole;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import com.digitilius.editoriallab.test_support.TestMembershipCleanup;
import com.digitilius.jmixsse.SseEvent;
import io.jmix.core.DataManager;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
class SseEventVisibilityTest {

    @Autowired
    DataManager dataManager;

    @Autowired
    SseEventVisibilityService visibilityService;

    final List<Object> toRemove = new ArrayList<>();
    final List<Object> memberships = new ArrayList<>();
    final List<Object> roleAssignments = new ArrayList<>();
    final List<User> users = new ArrayList<>();

    EditorialOffice office;
    EditorialOffice otherOffice;
    User editor;
    User author;
    User otherAuthor;
    User outsider;
    Article articleByAuthor;
    @BeforeEach
    void setUp() {
        office = saveOffice("sse-vis");
        otherOffice = saveOffice("sse-vis-other");
        editor = saveUser("sse-vis-editor");
        author = saveUser("sse-vis-author");
        otherAuthor = saveUser("sse-vis-other-author");
        outsider = saveUser("sse-vis-outsider");
        grantEditorRoles(editor);
        grantMemberRoles(author);
        grantMemberRoles(otherAuthor);
        grantMemberRoles(outsider);
        memberships.add(saveMembership(editor, office, MembershipRole.EDITOR));
        memberships.add(saveMembership(author, office, MembershipRole.AUTHOR));
        memberships.add(saveMembership(otherAuthor, office, MembershipRole.AUTHOR));
        memberships.add(saveMembership(outsider, otherOffice, MembershipRole.AUTHOR));
        articleByAuthor = saveArticle(author, office, "Visible article");
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.prepareOfficeTeardown(dataManager, List.of(office, otherOffice));
        toRemove.stream().filter(Article.class::isInstance)
                .forEach(entity -> TestMembershipCleanup.removeIgnoringMembershipRule(dataManager, entity));
        roleAssignments.forEach(entity -> TestMembershipCleanup.removeIgnoringMembershipRule(dataManager, entity));
        memberships.forEach(entity -> TestMembershipCleanup.removeIgnoringMembershipRule(dataManager, entity));
        users.forEach(user -> TestMembershipCleanup.removeIgnoringMembershipRule(dataManager, user));
        TestMembershipCleanup.removeIgnoringMembershipRule(dataManager, office);
        TestMembershipCleanup.removeIgnoringMembershipRule(dataManager, otherOffice);
    }

    @Test
    void editorSeesArticleInOffice() {
        assertThat(visible(editor.getId(), articleByAuthor.getId(), office.getId())).isTrue();
    }

    @Test
    void editorSeesRunFinishedForAccessibleArticle() {
        UUID runId = UUID.randomUUID();
        assertThat(visibleRunFinished(editor.getId(), articleByAuthor.getId(), office.getId(), runId)).isTrue();
    }

    @Test
    void otherAuthorDoesNotSeeRunFinished() {
        UUID runId = UUID.randomUUID();
        assertThat(visibleRunFinished(otherAuthor.getId(), articleByAuthor.getId(), office.getId(), runId))
                .isFalse();
    }

    @Test
    void authorSeesOwnArticle() {
        assertThat(visible(author.getId(), articleByAuthor.getId(), office.getId())).isTrue();
    }

    @Test
    void otherAuthorDoesNotSeeArticle() {
        assertThat(visible(otherAuthor.getId(), articleByAuthor.getId(), office.getId())).isFalse();
    }

    @Test
    void currentAssigneeSeesArticle() {
        Membership assigneeMembership = dataManager.load(Membership.class)
                .query("select m from editlab_Membership m where m.user.id = :userId and m.office.id = :officeId")
                .parameter("userId", otherAuthor.getId())
                .parameter("officeId", office.getId())
                .one();
        articleByAuthor.setCurrentAssignee(assigneeMembership);
        dataManager.save(articleByAuthor);
        assertThat(visible(otherAuthor.getId(), articleByAuthor.getId(), office.getId())).isTrue();
    }

    @Test
    void otherOfficeMemberDoesNotSeeArticle() {
        assertThat(visible(outsider.getId(), articleByAuthor.getId(), office.getId())).isFalse();
    }

    @Test
    void inactiveMembershipDoesNotSeeArticle() {
        Membership membership = dataManager.load(Membership.class)
                .query("select m from editlab_Membership m where m.user.id = :userId and m.office.id = :officeId")
                .parameter("userId", author.getId())
                .parameter("officeId", office.getId())
                .one();
        membership.setActive(false);
        dataManager.save(membership);
        assertThat(visible(author.getId(), articleByAuthor.getId(), office.getId())).isFalse();
    }

    @Test
    void unknownArticleIsNotVisible() {
        assertThat(visible(editor.getId(), UUID.randomUUID(), office.getId())).isFalse();
    }

    @Test
    void initiatorSeesChatDelta() {
        assertThat(visibleChatDelta(author.getId(), articleByAuthor.getId(), office.getId(), author.getId()))
                .isTrue();
    }

    @Test
    void otherAuthorDoesNotSeeChatDelta() {
        assertThat(visibleChatDelta(otherAuthor.getId(), articleByAuthor.getId(), office.getId(), author.getId()))
                .isFalse();
    }

    @Test
    void initiatorSeesChatMessage() {
        assertThat(visibleChatMessage(editor.getId(), articleByAuthor.getId(), office.getId(), editor.getId()))
                .isTrue();
    }

    @Test
    void chatHiddenFromUserWithoutArticleAccess() {
        assertThat(visibleChatMessage(otherAuthor.getId(), articleByAuthor.getId(), office.getId(), author.getId()))
                .isFalse();
    }

    private boolean visible(UUID userId, UUID articleId, UUID officeId) {
        SseEvent event = articleChangedEvent(articleId, officeId);
        return visibilityService.isVisible(event, userId);
    }

    private boolean visibleRunFinished(UUID userId, UUID articleId, UUID officeId, UUID runId) {
        SseEvent event = runFinishedEvent(articleId, officeId, runId);
        return visibilityService.isVisible(event, userId);
    }

    private SseEvent articleChangedEvent(UUID articleId, UUID officeId) {
        String payload = """
                {"type":"article.changed","articleId":"%s","officeId":"%s"}
                """.formatted(articleId, officeId);
        return new SseEvent(1L, Instant.now(), "article.changed", null, null, "office:" + officeId, payload);
    }

    private boolean visibleChatDelta(UUID userId, UUID articleId, UUID officeId, UUID initiatorUserId) {
        return visibilityService.isVisible(chatDeltaEvent(articleId, officeId, initiatorUserId), userId);
    }

    private boolean visibleChatMessage(UUID userId, UUID articleId, UUID officeId, UUID initiatorUserId) {
        return visibilityService.isVisible(chatMessageEvent(articleId, officeId, initiatorUserId), userId);
    }

    private SseEvent chatDeltaEvent(UUID articleId, UUID officeId, UUID initiatorUserId) {
        String payload = """
                {"type":"chat.delta","articleId":"%s","officeId":"%s","initiatorUserId":"%s","chatMessageId":"%s","seq":1,"delta":"x"}
                """.formatted(articleId, officeId, initiatorUserId, UUID.randomUUID());
        return new SseEvent(1L, Instant.now(), "chat.delta", null, null, "office:" + officeId, payload);
    }

    private SseEvent chatMessageEvent(UUID articleId, UUID officeId, UUID initiatorUserId) {
        String payload = """
                {"type":"chat.message","articleId":"%s","officeId":"%s","initiatorUserId":"%s","chatMessageId":"%s"}
                """.formatted(articleId, officeId, initiatorUserId, UUID.randomUUID());
        return new SseEvent(2L, Instant.now(), "chat.message", null, null, "office:" + officeId, payload);
    }

    private SseEvent runFinishedEvent(UUID articleId, UUID officeId, UUID runId) {
        String payload = """
                {"type":"run.finished","articleId":"%s","officeId":"%s","runId":"%s"}
                """.formatted(articleId, officeId, runId);
        return new SseEvent(1L, Instant.now(), "run.finished", null, null, "office:" + officeId, payload);
    }

    private EditorialOffice saveOffice(String suffix) {
        EditorialOffice entity = dataManager.create(EditorialOffice.class);
        entity.setName("SSE visibility " + suffix);
        entity.setSlug("sse-vis-" + suffix + "-" + System.nanoTime());
        EditorialOffice saved = dataManager.save(entity);
        toRemove.add(saved);
        return saved;
    }

    private User saveUser(String prefix) {
        User user = dataManager.create(User.class);
        user.setUsername(prefix + "-" + System.nanoTime());
        user = dataManager.save(user);
        users.add(user);
        return user;
    }

    private Membership saveMembership(User user, EditorialOffice savedOffice, MembershipRole role) {
        Membership membership = dataManager.create(Membership.class);
        membership.setUser(user);
        membership.setOffice(savedOffice);
        membership.setRole(role);
        membership.setActive(true);
        return dataManager.save(membership);
    }

    private Article saveArticle(User authorUser, EditorialOffice savedOffice, String title) {
        Membership authorMembership = dataManager.load(Membership.class)
                .query("select m from editlab_Membership m where m.user.id = :userId and m.office.id = :officeId")
                .parameter("userId", authorUser.getId())
                .parameter("officeId", savedOffice.getId())
                .one();
        Article article = dataManager.create(Article.class);
        article.setOffice(savedOffice);
        article.setTitle(title);
        article.setAuthor(authorMembership);
        article.setSource(ArticleSource.WRITER);
        Article saved = dataManager.save(article);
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
        roleAssignments.add(dataManager.save(assignment));
    }
}