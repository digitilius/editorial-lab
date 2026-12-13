// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.BasicEntity;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Event;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.security.EditorRole;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.security.OwnArticlesRole;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import io.jmix.core.security.AccessDeniedException;
import io.jmix.core.security.SystemAuthenticator;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class EventLogTest {

    @Autowired
    DataManager dataManager;

    @Autowired
    SystemAuthenticator systemAuthenticator;

    @Autowired
    EventLog eventLog;

    @Autowired
    ArticleService articleService;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    PlatformTransactionManager transactionManager;

    final List<Object> toRemove = new ArrayList<>();

    EditorialOffice officeOne;
    EditorialOffice officeTwo;
    User authorA;
    User authorB;
    User editor;
    User outsider;
    Membership membershipAuthorA;
    Membership membershipAuthorB;
    Membership membershipEditor;

    @BeforeEach
    void setUp() {
        officeOne = saveOffice("one");
        officeTwo = saveOffice("two");

        authorA = saveUser("author-a");
        authorB = saveUser("author-b");
        editor = saveUser("editor");
        outsider = saveUser("outsider");

        membershipAuthorA = saveMembership(authorA, officeOne, MembershipRole.AUTHOR);
        membershipAuthorB = saveMembership(authorB, officeOne, MembershipRole.AUTHOR);
        membershipEditor = saveMembership(editor, officeOne, MembershipRole.EDITOR);
        saveMembership(outsider, officeTwo, MembershipRole.AUTHOR);

        grantMemberRoles(authorA);
        grantMemberRoles(authorB);
        grantEditorRoles(editor);
        grantMemberRoles(outsider);
    }

    @Test
    void appendPersistsSummaryAtAndPayload() {
        Article article = runAs(authorA, () -> articleService.create(
                officeOne.getId(), "Payload title", ArticleSource.WRITER, null, null, null));
        toRemove.add(article);

        Event event = runAs(authorA, () -> eventLog.append(
                EventType.ARTICLE_CREATED,
                officeOne,
                article,
                membershipAuthorA,
                "version",
                UUID.randomUUID(),
                Map.of("key", "value")));

        toRemove.add(event);

        assertThat(event.getId()).isNotNull();
        assertThat(event.getAt()).isNotNull();
        assertThat(event.getSummary()).contains("Payload title");
        assertThat(event.getType()).isEqualTo(EventType.ARTICLE_CREATED);
        assertThat(parsePayload(event.getPayload()).get("key").asString()).isEqualTo("value");
    }

    @Test
    void appendRolledBackWithCallerTransactionIsNotStored() {
        UUID[] eventId = new UUID[1];
        TransactionTemplate tx = new TransactionTemplate(transactionManager);

        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            Event event = runAs(editor, () -> eventLog.append(
                    EventType.SETTINGS_CHANGED,
                    officeOne,
                    null,
                    membershipEditor,
                    null,
                    null,
                    null));
            eventId[0] = event.getId();
            throw new RuntimeException("rollback");
        })).isInstanceOf(RuntimeException.class);

        assertThat(eventId[0]).isNotNull();
        assertThat(dataManager.load(Event.class).id(eventId[0]).optional()).isEmpty();
    }

    @Test
    void memberOfAnotherOfficeDoesNotSeeEvent() {
        Event event = runAs(editor, () -> eventLog.append(
                EventType.DICTIONARY_CHANGED,
                officeOne,
                null,
                membershipEditor,
                null,
                null,
                null));
        toRemove.add(event);

        List<Event> visible = runAs(outsider, () -> dataManager.load(Event.class).all().list());
        assertThat(visible).isEmpty();
    }

    @Test
    void authorSeesOwnArticleAndOfficeLevelEventsNotOtherAuthorsArticle() {
        Article articleA = runAs(authorA, () -> articleService.create(
                officeOne.getId(), "Mine", ArticleSource.WRITER, null, null, null));
        Article articleB = runAs(authorB, () -> articleService.create(
                officeOne.getId(), "Theirs", ArticleSource.WRITER, null, null, null));
        toRemove.add(articleA);
        toRemove.add(articleB);

        Event officeEvent = runAs(editor, () -> eventLog.append(
                EventType.SETTINGS_CHANGED, officeOne, null, membershipEditor, null, null, null));
        Event eventA = runAs(authorA, () -> eventLog.append(
                EventType.ARTICLE_CREATED, officeOne, articleA, membershipAuthorA, null, null, null));
        Event eventB = runAs(authorB, () -> eventLog.append(
                EventType.ARTICLE_CREATED, officeOne, articleB, membershipAuthorB, null, null, null));
        toRemove.add(officeEvent);
        toRemove.add(eventA);
        toRemove.add(eventB);

        List<UUID> visible = runAs(authorA, () -> dataManager.load(Event.class).all().list()).stream()
                .map(BasicEntity::getId)
                .toList();
        assertThat(visible).contains(officeEvent.getId(), eventA.getId()).doesNotContain(eventB.getId());
    }

    @Test
    void editorSeesAllOfficeEvents() {
        Article articleA = runAs(authorA, () -> articleService.create(
                officeOne.getId(), "A", ArticleSource.WRITER, null, null, null));
        Article articleB = runAs(authorB, () -> articleService.create(
                officeOne.getId(), "B", ArticleSource.WRITER, null, null, null));
        toRemove.add(articleA);
        toRemove.add(articleB);

        Event eventA = runAs(authorA, () -> eventLog.append(
                EventType.VERSION_COMMITTED, officeOne, articleA, membershipAuthorA, null, null, null));
        Event eventB = runAs(authorB, () -> eventLog.append(
                EventType.VERSION_COMMITTED, officeOne, articleB, membershipAuthorB, null, null, null));
        toRemove.add(eventA);
        toRemove.add(eventB);

        List<UUID> visible = runAs(editor, () -> dataManager.load(Event.class).all().list()).stream()
                .map(BasicEntity::getId)
                .toList();
        assertThat(visible).contains(eventA.getId(), eventB.getId());
    }

    @Test
    void restrictedUserCannotUpdateOrDeleteEvent() {
        Article article = runAs(authorA, () -> articleService.create(
                officeOne.getId(), "Locked", ArticleSource.WRITER, null, null, null));
        toRemove.add(article);

        Event event = runAs(authorA, () -> eventLog.append(
                EventType.ARTICLE_CHANGED, officeOne, article, membershipAuthorA, null, null, null));
        toRemove.add(event);
        UUID eventId = event.getId();

        runAs(authorA, () -> {
            Event loaded = dataManager.load(Event.class).id(eventId).one();
            loaded.setSummary("Tampered");
            assertThatThrownBy(() -> dataManager.save(loaded))
                    .isInstanceOf(AccessDeniedException.class);
            return null;
        });

        runAs(authorA, () -> {
            Event loaded = dataManager.load(Event.class).id(eventId).one();
            assertThatThrownBy(() -> dataManager.remove(loaded))
                    .isInstanceOf(AccessDeniedException.class);
            return null;
        });
    }

    @Test
    void officeArticleMismatchThrows() {
        Article article = runAs(authorA, () -> articleService.create(
                officeOne.getId(), "Mismatch", ArticleSource.WRITER, null, null, null));
        toRemove.add(article);

        assertThatThrownBy(() -> runAs(editor, () -> eventLog.append(
                EventType.ARTICLE_CREATED,
                officeTwo,
                article,
                membershipEditor,
                null,
                null,
                null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("office");
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.prepareOfficeTeardown(dataManager, List.of(officeOne, officeTwo));
        for (int i = toRemove.size() - 1; i >= 0; i--) {
            removeIgnoringLastEditorRule(toRemove.get(i));
        }
    }

    private JsonNode parsePayload(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private EditorialOffice saveOffice(String suffix) {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Event log " + suffix);
        office.setSlug("event-log-" + suffix + "-" + System.nanoTime());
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
}