// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.BasicEntity;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.security.OwnArticlesRole;
import com.digitilius.editoriallab.service.ArticleService;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.EngineContainers;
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
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;

/**
 * Deployment, process start and the task operations of the core against the real engine image.
 * Skipped when Docker is not available.
 */
@SpringBootTest
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
@Testcontainers(disabledWithoutDocker = true)
class FirstSliceEngineIntegrationTest {

    @DynamicPropertySource
    static void engineProperties(DynamicPropertyRegistry registry) {
        EngineContainers.register(registry);
    }

    @Autowired
    DataManager dataManager;

    @Autowired
    SystemAuthenticator systemAuthenticator;

    @Autowired
    ArticleService articleService;

    @Autowired
    ArticleProcessStarter articleProcessStarter;

    @Autowired
    ProcessDeployer processDeployer;

    @MockitoSpyBean
    EngineClient engineClient;

    final List<Object> toRemove = new ArrayList<>();

    EditorialOffice office;
    User author;
    Membership authorMembership;

    @BeforeEach
    void setUp() {
        office = dataManager.create(EditorialOffice.class);
        office.setName("Engine office");
        office.setSlug("engine-office-" + System.nanoTime());
        office = dataManager.save(office);
        toRemove.add(office);

        author = dataManager.create(User.class);
        author.setUsername("engine-author-" + System.nanoTime());
        author = dataManager.save(author);
        toRemove.add(author);

        authorMembership = dataManager.create(Membership.class);
        authorMembership.setUser(author);
        authorMembership.setOffice(office);
        authorMembership.setRole(MembershipRole.AUTHOR);
        authorMembership.setActive(true);
        authorMembership = dataManager.save(authorMembership);
        toRemove.add(authorMembership);

        assignRole(MemberRole.CODE, RoleAssignmentRoleType.RESOURCE);
        assignRole(IsolationRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
        assignRole(OwnArticlesRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
    }

    @AfterEach
    void tearDown() {
        Mockito.reset(engineClient);
        TestEventCleanup.prepareOfficeTeardownFromObjects(dataManager, toRemove);
        for (int i = toRemove.size() - 1; i >= 0; i--) {
            remove(toRemove.get(i));
        }
    }

    @Test
    void articleCreationStartsProcessWithDraftTaskForAuthor() {
        Article article = createArticle("Process start");

        String processInstanceId = reload(article).getProcessInstanceId();
        assertThat(processInstanceId).isNotNull();

        List<EngineProcessInstance> running = engineClient.findProcessInstances(tenant(), article.getId().toString());
        assertThat(running).extracting(EngineProcessInstance::id).containsExactly(processInstanceId);

        List<EngineTask> tasks = engineClient.tasksOfProcessInstance(processInstanceId);
        assertThat(tasks).hasSize(1);
        assertThat(tasks.getFirst().taskDefinitionKey()).isEqualTo(FirstSliceProcess.TASK_DRAFT);
        assertThat(tasks.getFirst().assignee()).isEqualTo(authorMembership.getId().toString());
        assertThat(tasks.getFirst().tenantId()).isEqualTo(tenant());
    }

    @Test
    void deploymentIsIdempotentPerOffice() {
        processDeployer.forgetDeployments();
        processDeployer.ensureDeployed(office.getId());
        processDeployer.forgetDeployments();
        processDeployer.ensureDeployed(office.getId());
        processDeployer.deployAllOffices();

        assertThat(engineClient.findDeployments(tenant(), processDeployer.deploymentName())).hasSize(1);
    }

    @Test
    void repeatedStartReusesRunningInstance() {
        Article article = createArticle("Repeated start");
        String first = reload(article).getProcessInstanceId();

        // A lost answer: the engine started the process, but the core did not store its id.
        Article stored = reload(article);
        stored.setProcessInstanceId(null);
        systemAuthenticator.runWithSystem(() -> dataManager.save(stored));

        assertThat(articleProcessStarter.start(article.getId())).isEqualTo(first);
        assertThat(reload(article).getProcessInstanceId()).isEqualTo(first);
        assertThat(engineClient.findProcessInstances(tenant(), article.getId().toString())).hasSize(1);
    }

    @Test
    void engineFailureDoesNotFailArticleCreation() {
        doThrow(new EngineUnavailableException("engine down", null))
                .when(engineClient).startProcess(anyString(), anyString(), anyString(), anyMap());

        Article article = createArticle("Engine down");

        assertThat(reload(article).getProcessInstanceId()).isNull();

        Mockito.reset(engineClient);
        assertThat(articleProcessStarter.tryStart(article.getId())).isPresent();
        assertThat(reload(article).getProcessInstanceId()).isNotNull();
    }

    @Test
    void reviewTaskCanBeClaimedOnceAndCompleted() {
        Article article = createArticle("Review");
        String processInstanceId = reload(article).getProcessInstanceId();
        EngineTask draft = engineClient.tasksOfProcessInstance(processInstanceId).getFirst();

        engineClient.complete(draft.id(), Map.of());

        EngineTask review = engineClient.tasksOfProcessInstance(processInstanceId).getFirst();
        assertThat(review.taskDefinitionKey()).isEqualTo(FirstSliceProcess.TASK_REVIEW);
        assertThat(review.assignee()).isNull();
        assertThat(engineClient.candidateGroups(review.id())).containsExactly(tenant() + ":editor");

        engineClient.claim(review.id(), "editor-one");
        engineClient.claim(review.id(), "editor-one");
        assertThatThrownBy(() -> engineClient.claim(review.id(), "editor-two"))
                .isInstanceOf(EngineConflictException.class);

        engineClient.complete(review.id(), Map.of(FirstSliceProcess.VAR_REVIEW_DECISION, "closeMeaning"));

        assertThat(engineClient.getTask(review.id())).isEmpty();
        assertThat(engineClient.getProcessInstance(processInstanceId)).isEmpty();
        EngineHistoricProcessInstance history = engineClient.getHistoricProcessInstance(processInstanceId).orElseThrow();
        assertThat(history.finished()).isTrue();
        assertThat(history.endActivityId()).isEqualTo("end");
    }

    private Article createArticle(String title) {
        Article article = systemAuthenticator.withUser(author.getUsername(), () -> articleService.create(
                office.getId(), title, ArticleSource.WRITER, null, null, null));
        toRemove.add(article);
        return article;
    }

    private Article reload(Article article) {
        return systemAuthenticator.withSystem(() -> dataManager.load(Article.class).id(article.getId()).one());
    }

    private String tenant() {
        return office.getId().toString();
    }

    private void assignRole(String roleCode, String roleType) {
        RoleAssignmentEntity assignment = dataManager.create(RoleAssignmentEntity.class);
        assignment.setUsername(author.getUsername());
        assignment.setRoleCode(roleCode);
        assignment.setRoleType(roleType);
        toRemove.add(dataManager.save(assignment));
    }

    private void remove(Object entity) {
        if (!(entity instanceof BasicEntity basic) || basic.getId() == null) {
            if (entity instanceof RoleAssignmentEntity assignment) {
                dataManager.remove(assignment);
            }
            return;
        }
        dataManager.load(entity.getClass()).id(basic.getId()).optional().ifPresent(loaded ->
                dataManager.save(new SaveContext()
                        .removing(loaded)
                        .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
    }
}
