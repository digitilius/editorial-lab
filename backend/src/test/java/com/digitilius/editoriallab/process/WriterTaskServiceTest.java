// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.AuthorKind;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.VersionReason;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class WriterTaskServiceTest {

    private static final String PROCESS_INSTANCE_ID = "pi-writer-service";
    private static final String WRITER_TASK_ID = "writer-task-1";
    private static final String DRAFT_TASK_ID = "draft-task-1";

    @Autowired
    WriterTaskService writerTaskService;

    @Autowired
    DataManager dataManager;

    @MockitoBean
    EngineClient engineClient;

    @MockitoBean
    TaskProjection taskProjection;

    EditorialOffice office;
    Membership authorMembership;
    Article article;

    @BeforeEach
    void seed() {
        office = dataManager.create(EditorialOffice.class);
        office.setName("Writer service office");
        office.setSlug("writer-service-" + System.nanoTime());
        office = dataManager.save(office);

        User author = dataManager.create(User.class);
        author.setUsername("writer-author-" + System.nanoTime());
        author.setActive(true);
        author = dataManager.save(author);

        authorMembership = dataManager.create(Membership.class);
        authorMembership.setUser(author);
        authorMembership.setOffice(office);
        authorMembership.setRole(MembershipRole.AUTHOR);
        authorMembership.setActive(true);
        authorMembership = dataManager.save(authorMembership);

        article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Writer article");
        article.setAuthor(authorMembership);
        article.setSource(ArticleSource.WRITER);
        article.setState(ArticleState.ASSIGNMENT);
        article.setProcessInstanceId(PROCESS_INSTANCE_ID);
        article = dataManager.save(article);
    }

    @AfterEach
    void cleanup() {
        UUID officeId = office.getId();
        TestEventCleanup.deleteForOfficeIds(dataManager, List.of(officeId));
        dataManager.load(Article.class)
                .query("select e from editlab_Article e where e.office.id = :o")
                .parameter("o", officeId)
                .list()
                .forEach(loaded -> {
                    loaded.setCurrentVersion(null);
                    dataManager.save(loaded);
                });
        removeAll(TextVersion.class, "editlab_TextVersion", officeId);
        removeAll(Article.class, "editlab_Article", officeId);
        removeAll(Membership.class, "editlab_Membership", officeId);
        dataManager.remove(office);
    }

    @Test
    void completeWriterTask_completesWhenCurrentVersionIsAgent() {
        attachAgentVersion();
        stubWriterTask();

        writerTaskService.completeWriterTask(article.getId());

        verify(engineClient).complete(WRITER_TASK_ID, Map.of());
        verify(taskProjection).reconcileArticle(article.getId());
    }

    @Test
    void completeWriterTask_notAvailableWithoutAgentVersion() {
        stubWriterTask();

        assertThatThrownBy(() -> writerTaskService.completeWriterTask(article.getId()))
                .isInstanceOfSatisfying(
                        ProcessActionException.class,
                        e -> assertThat(e.getReason()).isEqualTo(ProcessActionException.Reason.NOT_AVAILABLE));

        verify(engineClient, never()).complete(any(), any());
    }

    @Test
    void completeWriterTaskForTakeOver_completesWithoutAgentVersion() {
        stubWriterTask();

        writerTaskService.completeWriterTaskForTakeOver(article.getId());

        verify(engineClient).complete(WRITER_TASK_ID, Map.of());
        verify(taskProjection).reconcileArticle(article.getId());
    }

    @Test
    void completeWriterTask_idempotentWhenOnlyDraftActive() {
        when(engineClient.tasksOfProcessInstance(PROCESS_INSTANCE_ID))
                .thenReturn(List.of(draftTask()));

        assertThatCode(() -> writerTaskService.completeWriterTaskForTakeOver(article.getId()))
                .doesNotThrowAnyException();

        verify(engineClient, never()).complete(any(), any());
        verify(taskProjection, never()).reconcileArticle(any());
    }

    private void stubWriterTask() {
        when(engineClient.tasksOfProcessInstance(PROCESS_INSTANCE_ID)).thenReturn(List.of(writerTask()));
    }

    private EngineTask writerTask() {
        return new EngineTask(
                WRITER_TASK_ID,
                null,
                ArticleCycleProcess.TASK_WRITER,
                UUID.randomUUID().toString(),
                PROCESS_INSTANCE_ID,
                null,
                office.getId().toString(),
                null);
    }

    private EngineTask draftTask() {
        return new EngineTask(
                DRAFT_TASK_ID,
                null,
                ArticleCycleProcess.TASK_DRAFT,
                authorMembership.getId().toString(),
                PROCESS_INSTANCE_ID,
                null,
                office.getId().toString(),
                null);
    }

    private void attachAgentVersion() {
        TextVersion version = dataManager.create(TextVersion.class);
        version.setArticle(article);
        version.setOffice(office);
        version.setNumber(1);
        version.setReason(VersionReason.MANUAL);
        version.setCommittedBy(authorMembership);
        version.setAuthorKind(AuthorKind.AGENT);
        version.setDocument("{}");
        version.setPlainText("agent text");
        version.setHash("b".repeat(64));
        version = dataManager.save(version);
        article.setCurrentVersion(version);
        dataManager.save(article);
    }

    private <T> void removeAll(Class<T> type, String entityName, UUID officeId) {
        dataManager.load(type)
                .query("select e from " + entityName + " e where e.office.id = :o")
                .parameter("o", officeId)
                .list()
                .forEach(entity -> dataManager.save(new SaveContext()
                        .removing(entity)
                        .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
    }
}