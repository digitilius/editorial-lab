// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.events;

import com.digitilius.editoriallab.document.PastePlainTextConverter;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.security.OwnArticlesRole;
import com.digitilius.editoriallab.service.ArticlePatchCommand;
import com.digitilius.editoriallab.service.ArticleService;
import com.digitilius.editoriallab.service.DraftService;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import com.digitilius.editoriallab.test_support.TestMembershipCleanup;
import com.digitilius.jmixsse.SseEvent;
import com.digitilius.jmixsse.SseJournal;
import io.jmix.core.DataManager;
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
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
class SsePublishingTest {

    @Autowired
    DataManager dataManager;

    @Autowired
    SystemAuthenticator systemAuthenticator;

    @Autowired
    ArticleService articleService;

    @Autowired
    DraftService draftService;

    @Autowired
    SseJournal sseJournal;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    PlatformTransactionManager transactionManager;

    final List<Object> toRemove = new ArrayList<>();
    final List<Object> memberships = new ArrayList<>();
    final List<Object> roleAssignments = new ArrayList<>();

    EditorialOffice office;
    User author;

    @BeforeEach
    void setUp() {
        office = saveOffice("sse-pub");
        author = saveUser("sse-pub-author");
        memberships.add(saveMembership(author, office, MembershipRole.AUTHOR));
        grantMemberRoles(author);
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.prepareOfficeTeardown(dataManager, List.of(office));
        toRemove.stream().filter(Article.class::isInstance)
                .forEach(entity -> TestMembershipCleanup.removeIgnoringMembershipRule(dataManager, entity));
        roleAssignments.forEach(entity -> TestMembershipCleanup.removeIgnoringMembershipRule(dataManager, entity));
        memberships.forEach(entity -> TestMembershipCleanup.removeIgnoringMembershipRule(dataManager, entity));
        toRemove.stream().filter(User.class::isInstance)
                .forEach(entity -> TestMembershipCleanup.removeIgnoringMembershipRule(dataManager, entity));
        TestMembershipCleanup.removeIgnoringMembershipRule(dataManager, office);
    }

    @Test
    void articlePatchAppendsOneSseJournalRecordWithContractPayload() {
        Article article = runAs(author, () -> articleService.create(
                office.getId(), "Patch", ArticleSource.WRITER, null, null, null));
        toRemove.add(article);

        int before = sseJournal.findAfter(-1, 10_000).size();
        runAs(author, () -> articleService.patch(
                article.getId(),
                new ArticlePatchCommand(
                        Optional.of("Renamed"),
                        Optional.empty(),
                        Optional.empty(),
                        false)));

        long domainChanged = dataManager.loadValue(
                "select count(e) from editlab_Event e where e.article.id = :articleId and e.type = :type",
                Long.class)
                .parameter("articleId", article.getId())
                .parameter("type", com.digitilius.editoriallab.entity.EventType.ARTICLE_CHANGED)
                .one();
        assertThat(domainChanged).isEqualTo(1);

        List<SseEvent> journal = sseJournal.findAfter(-1, 10_000);
        assertThat(journal).hasSize(before + 1);
        SseEvent latest = journal.getLast();
        assertThat(latest.type()).isEqualTo("article.changed");
        assertThat(latest.tenantId()).isNull();
        assertThat(latest.userId()).isNull();
        assertThat(latest.topic()).isEqualTo("office:" + office.getId());
        JsonNode payload = parsePayload(latest.payload());
        assertThat(payload.path("type").asString()).isEqualTo("article.changed");
        assertThat(payload.path("articleId").asString()).isEqualTo(article.getId().toString());
        assertThat(payload.path("officeId").asString()).isEqualTo(office.getId().toString());
    }

    @Test
    void rollbackWritesNoSseJournalRecord() {
        Article article = runAs(author, () -> articleService.create(
                office.getId(), "Rollback", ArticleSource.WRITER, null, null, null));
        toRemove.add(article);
        int before = sseJournal.findAfter(-1, 10_000).size();

        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.executeWithoutResult(status -> {
            runAs(author, () -> articleService.patch(
                    article.getId(),
                    new ArticlePatchCommand(
                            Optional.of("Rolled back"),
                            Optional.empty(),
                            Optional.empty(),
                            false)));
            status.setRollbackOnly();
        });

        assertThat(sseJournal.findAfter(-1, 10_000)).hasSize(before);
    }

    @Test
    void draftAutosaveWritesNoSseJournalRecord() {
        Article article = runAs(author, () -> articleService.create(
                office.getId(), "Draft", ArticleSource.WRITER, null, null, null));
        toRemove.add(article);
        int before = sseJournal.findAfter(-1, 10_000).size();

        runAs(author, () -> draftService.save(
                article.getId(),
                0,
                PastePlainTextConverter.fromPlainText(objectMapper, "autosaved")));

        assertThat(sseJournal.findAfter(-1, 10_000)).hasSize(before);
    }

    private JsonNode parsePayload(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private <T> T runAs(User user, java.util.function.Supplier<T> action) {
        return systemAuthenticator.withUser(user.getUsername(), action::get);
    }

    private void runAs(User user, Runnable action) {
        systemAuthenticator.withUser(user.getUsername(), () -> {
            action.run();
            return null;
        });
    }

    private EditorialOffice saveOffice(String suffix) {
        EditorialOffice entity = dataManager.create(EditorialOffice.class);
        entity.setName("SSE publish " + suffix);
        entity.setSlug("sse-pub-" + suffix + "-" + System.nanoTime());
        EditorialOffice saved = dataManager.save(entity);
        toRemove.add(saved);
        return saved;
    }

    private User saveUser(String prefix) {
        User user = dataManager.create(User.class);
        user.setUsername(prefix + "-" + System.nanoTime());
        user = dataManager.save(user);
        toRemove.add(user);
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
        roleAssignments.add(dataManager.save(assignment));
    }
}