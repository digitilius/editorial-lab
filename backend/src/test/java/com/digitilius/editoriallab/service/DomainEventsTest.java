// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.api.generated.model.Dictionary;
import com.digitilius.editoriallab.api.generated.model.DictionaryEntry;
import com.digitilius.editoriallab.api.generated.model.DictionaryKind;
import com.digitilius.editoriallab.api.generated.model.OfficeSettings;
import com.digitilius.editoriallab.api.generated.model.CheckType;
import com.digitilius.editoriallab.api.service.DictionaryApiService;
import com.digitilius.editoriallab.api.service.OfficeSettingsApiService;
import com.digitilius.editoriallab.document.PastePlainTextConverter;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.BasicEntity;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Event;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.VersionReason;
import com.digitilius.editoriallab.security.EditorRole;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.security.NotOfficeMemberException;
import com.digitilius.editoriallab.security.OwnArticlesRole;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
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

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class DomainEventsTest {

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
    DictionaryApiService dictionaryApiService;

    @Autowired
    OfficeSettingsApiService officeSettingsApiService;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    PlatformTransactionManager transactionManager;

    final List<Object> toRemove = new ArrayList<>();

    EditorialOffice office;
    User author;
    User editor;
    Membership membershipAuthor;
    Membership membershipEditor;

    @BeforeEach
    void setUp() {
        office = saveOffice("domain-events");
        author = saveUser("domain-author");
        editor = saveUser("domain-editor");
        membershipAuthor = saveMembership(author, office, MembershipRole.AUTHOR);
        membershipEditor = saveMembership(editor, office, MembershipRole.EDITOR);
        grantMemberRoles(author);
        grantEditorRoles(editor);
    }

    @Test
    void articleCreateAppendsCreatedEvent() {
        Article article = runAs(author, () -> articleService.create(
                office.getId(), "New", ArticleSource.WRITER, null, null, null));
        toRemove.add(article);

        List<Event> events = articleEvents(article.getId());
        assertThat(events).hasSize(1);
        Event created = events.getFirst();
        assertThat(created.getType()).isEqualTo(EventType.ARTICLE_CREATED);
        assertThat(created.getOffice().getId()).isEqualTo(office.getId());
        assertThat(created.getArticle().getId()).isEqualTo(article.getId());
        assertThat(created.getActor().getId()).isEqualTo(membershipAuthor.getId());
        assertThat(parsePayload(created.getPayload()).get("source").asString()).isEqualTo("writer");
    }

    @Test
    void articlePatchAppendsChangedEventWithFields() {
        Article article = runAs(author, () -> articleService.create(
                office.getId(), "Patch me", ArticleSource.WRITER, null, null, null));
        toRemove.add(article);

        runAs(author, () -> articleService.patch(
                article.getId(),
                new ArticlePatchCommand(
                        Optional.of("Renamed"),
                        Optional.of("Reqs"),
                        Optional.of(LocalDate.of(2026, 12, 31)),
                        false)));

        List<Event> events = articleEvents(article.getId());
        assertThat(events).hasSize(2);
        Event changed = events.get(1);
        assertThat(changed.getType()).isEqualTo(EventType.ARTICLE_CHANGED);
        assertThat(changed.getActor().getId()).isEqualTo(membershipAuthor.getId());
        JsonNode fields = parsePayload(changed.getPayload()).get("fields");
        assertThat(fields).containsExactly(
                text("title"), text("requirementsText"), text("deadline"));
    }

    @Test
    void articlePatchWithNoRealChangesAppendsNoChangedEvent() {
        Article article = runAs(author, () -> articleService.create(
                office.getId(), "Stable", ArticleSource.WRITER, null, null, null));
        toRemove.add(article);

        runAs(author, () -> articleService.patch(
                article.getId(),
                new ArticlePatchCommand(
                        Optional.of("Stable"),
                        Optional.empty(),
                        Optional.empty(),
                        false)));

        assertThat(articleEvents(article.getId())).hasSize(1);
    }

    @Test
    void versionCommitAppendsVersionCommittedAndArticleChanged() {
        Article article = runAs(author, () -> articleService.create(
                office.getId(), "Commit", ArticleSource.PASTE, null, null, "hello"));
        toRemove.add(article);

        runAs(author, () -> versionService.commit(
                article.getId(), VersionReason.MANUAL, null, null, null));

        List<Event> events = articleEvents(article.getId());
        assertThat(events).hasSize(3);
        Event created = events.get(0);
        assertThat(created.getType()).isEqualTo(EventType.ARTICLE_CREATED);

        Event versionEvent = events.get(1);
        assertThat(versionEvent.getType()).isEqualTo(EventType.VERSION_COMMITTED);
        assertThat(versionEvent.getTargetType()).isEqualTo("TextVersion");
        assertThat(versionEvent.getTargetId()).isNotNull();
        assertThat(versionEvent.getActor().getId()).isEqualTo(membershipAuthor.getId());
        JsonNode versionPayload = parsePayload(versionEvent.getPayload());
        assertThat(versionPayload.get("number").asInt()).isEqualTo(1);
        assertThat(versionPayload.get("reason").asString()).isEqualTo("manual");

        Event articleChanged = events.get(2);
        assertThat(articleChanged.getType()).isEqualTo(EventType.ARTICLE_CHANGED);
        assertThat(parsePayload(articleChanged.getPayload()).get("fields"))
                .containsExactly(text("currentVersion"));
    }

    @Test
    void draftAutosaveAppendsNoEvent() {
        Article article = runAs(author, () -> articleService.create(
                office.getId(), "Draft", ArticleSource.WRITER, null, null, null));
        toRemove.add(article);
        int before = articleEvents(article.getId()).size();

        runAs(author, () -> draftService.save(
                article.getId(),
                0,
                PastePlainTextConverter.fromPlainText(objectMapper, "edited")));

        assertThat(articleEvents(article.getId())).hasSize(before);
    }

    @Test
    void staleDraftSaveAppendsNoEvent() {
        Article article = runAs(author, () -> articleService.create(
                office.getId(), "Stale draft", ArticleSource.WRITER, null, null, null));
        toRemove.add(article);
        int before = articleEvents(article.getId()).size();

        assertThatThrownBy(() -> runAs(author, () -> draftService.save(
                article.getId(),
                1,
                PastePlainTextConverter.fromPlainText(objectMapper, "nope"))))
                .isInstanceOf(DraftConflictException.class);

        assertThat(articleEvents(article.getId())).hasSize(before);
    }

    @Test
    void dictionaryAndEntryMutationsAppendDictionaryChanged() {
        Dictionary body = new Dictionary();
        body.setKind(DictionaryKind.GLOSSARY);
        body.setName("Terms");
        Dictionary dictionary = runAs(editor, () -> dictionaryApiService.createDictionary(
                editor.getId(), office.getId(), body));
        UUID dictionaryId = dictionary.getId();

        Event createdDict = latestOfficeLevelEvent();
        assertThat(createdDict.getType()).isEqualTo(EventType.DICTIONARY_CHANGED);
        assertThat(createdDict.getTargetType()).isEqualTo("Dictionary");
        assertThat(createdDict.getTargetId()).isEqualTo(dictionaryId);
        assertThat(createdDict.getActor().getId()).isEqualTo(membershipEditor.getId());
        assertThat(parsePayload(createdDict.getPayload()).get("action").asString()).isEqualTo("created");
        assertThat(parsePayload(createdDict.getPayload()).has("entryId")).isFalse();

        Dictionary patchDict = new Dictionary();
        patchDict.setName("Terms v2");
        runAs(editor, () -> dictionaryApiService.patchDictionary(
                editor.getId(), office.getId(), dictionaryId, patchDict));
        Event updatedDict = latestOfficeLevelEvent();
        assertThat(parsePayload(updatedDict.getPayload()).get("action").asString()).isEqualTo("updated");

        DictionaryEntry entryBody = new DictionaryEntry("alpha");
        DictionaryEntry entry = runAs(editor, () -> dictionaryApiService.createEntry(
                editor.getId(), office.getId(), dictionaryId, entryBody));
        UUID entryId = entry.getId();
        Event createdEntry = latestOfficeLevelEvent();
        assertThat(parsePayload(createdEntry.getPayload()).get("action").asString()).isEqualTo("created");
        assertThat(parsePayload(createdEntry.getPayload()).get("entryId").asText())
                .isEqualTo(entryId.toString());

        DictionaryEntry entryPatch = new DictionaryEntry("alpha");
        entryPatch.setPreferred("beta");
        runAs(editor, () -> dictionaryApiService.patchEntry(
                editor.getId(), office.getId(), dictionaryId, entryId, entryPatch));
        Event updatedEntry = latestOfficeLevelEvent();
        assertThat(parsePayload(updatedEntry.getPayload()).get("action").asString()).isEqualTo("updated");
        assertThat(parsePayload(updatedEntry.getPayload()).get("entryId").asText())
                .isEqualTo(entryId.toString());

        runAs(editor, () -> {
            dictionaryApiService.deleteEntry(editor.getId(), office.getId(), dictionaryId, entryId);
            return null;
        });
        Event deletedEntry = latestOfficeLevelEvent();
        assertThat(parsePayload(deletedEntry.getPayload()).get("action").asString()).isEqualTo("deleted");

        runAs(editor, () -> {
            dictionaryApiService.deleteDictionary(editor.getId(), office.getId(), dictionaryId);
            return null;
        });
        Event deletedDict = latestOfficeLevelEvent();
        assertThat(parsePayload(deletedDict.getPayload()).get("action").asString()).isEqualTo("deleted");
        assertThat(deletedDict.getTargetId()).isEqualTo(dictionaryId);
    }

    @Test
    void officeSettingsPutAppendsSettingsChanged() {
        OfficeSettings body = new OfficeSettings();
        body.setEnabledChecks(List.of(CheckType.TYPOGRAPHY));

        runAs(editor, () -> officeSettingsApiService.putSettings(editor.getId(), office.getId(), body));

        Event event = latestOfficeLevelEvent();
        assertThat(event.getType()).isEqualTo(EventType.SETTINGS_CHANGED);
        assertThat(event.getTargetType()).isEqualTo("OfficeSettings");
        assertThat(event.getTargetId()).isNotNull();
        assertThat(event.getArticle()).isNull();
        assertThat(event.getActor().getId()).isEqualTo(membershipEditor.getId());
    }

    @Test
    void failedOperationRollsBackAppendedEvent() {
        User stranger = saveUser("no-member");
        grantMemberRoles(stranger);

        long before = countAllEvents();

        assertThatThrownBy(() -> runAs(stranger, () -> articleService.create(
                office.getId(), "Nope", ArticleSource.WRITER, null, null, null)))
                .isInstanceOf(NotOfficeMemberException.class);

        assertThat(countAllEvents()).isEqualTo(before);

        Article article = runAs(author, () -> articleService.create(
                office.getId(), "Rollback", ArticleSource.WRITER, null, null, null));
        toRemove.add(article);
        UUID articleId = article.getId();
        int eventsBeforePatch = articleEvents(articleId).size();

        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> runAs(author, () -> {
            articleService.patch(
                    articleId,
                    new ArticlePatchCommand(Optional.of("Rolled back"), Optional.empty(), Optional.empty(), false));
            throw new RuntimeException("rollback patch");
        }))).isInstanceOf(RuntimeException.class);

        assertThat(articleEvents(articleId)).hasSize(eventsBeforePatch);
    }

    private List<Event> articleEvents(UUID articleId) {
        return dataManager.load(Event.class)
                .query("select e from editlab_Event e where e.article.id = :articleId order by e.at, e.id")
                .parameter("articleId", articleId)
                .list();
    }

    private Event latestOfficeLevelEvent() {
        List<Event> events = dataManager.load(Event.class)
                .query("select e from editlab_Event e where e.office.id = :officeId and e.article is null "
                        + "order by e.at desc, e.id desc")
                .parameter("officeId", office.getId())
                .maxResults(1)
                .list();
        assertThat(events).isNotEmpty();
        Event event = events.getFirst();
        toRemove.add(event);
        return event;
    }

    private long countAllEvents() {
        Long count = dataManager.loadValue("select count(e) from editlab_Event e", Long.class).one();
        return count == null ? 0L : count;
    }

    private static JsonNode text(String value) {
        return tools.jackson.databind.node.JsonNodeFactory.instance.textNode(value);
    }

    private JsonNode parsePayload(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private EditorialOffice saveOffice(String suffix) {
        EditorialOffice savedOffice = dataManager.create(EditorialOffice.class);
        savedOffice.setName("Domain events " + suffix);
        savedOffice.setSlug("domain-events-" + suffix + "-" + System.nanoTime());
        savedOffice = dataManager.save(savedOffice);
        toRemove.add(savedOffice);
        return savedOffice;
    }

    private User saveUser(String prefix) {
        User user = dataManager.create(User.class);
        user.setUsername(prefix + "-" + System.nanoTime());
        User saved = dataManager.save(user);
        toRemove.add(saved);
        return saved;
    }

    private Membership saveMembership(User user, EditorialOffice savedOffice, MembershipRole role) {
        Membership membership = dataManager.create(Membership.class);
        membership.setUser(user);
        membership.setOffice(savedOffice);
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

    @AfterEach
    void tearDown() {
        TestEventCleanup.prepareOfficeTeardown(dataManager, List.of(office));
        for (int i = toRemove.size() - 1; i >= 0; i--) {
            removeIgnoringLastEditorRule(toRemove.get(i));
        }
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