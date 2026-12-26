// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.DictionaryEntryStatus;
import com.digitilius.editoriallab.entity.DictionaryKind;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.process.GlossaryTermApprovalProcess;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.process.EngineExternalJob;
import com.digitilius.editoriallab.process.TranslationCycleProcess;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import java.util.List;
import io.jmix.core.DataManager;
import io.jmix.core.security.UserRepository;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class GlossaryApplyHandlerTest {

    @Autowired
    GlossaryApplyHandler handler;

    @Autowired
    EngineWorkerProperties workerProperties;

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    EditorialOffice office;
    Article article;
    Membership author;

    @BeforeEach
    void setUp() {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = dataManager.create(EditorialOffice.class);
        office.setName("Glossary stub office");
        office.setSlug("glossary-stub-" + System.nanoTime());
        office = dataManager.save(office);

        author = dataManager.create(Membership.class);
        author.setUser(admin);
        author.setOffice(office);
        author.setRole(MembershipRole.AUTHOR);
        author.setActive(true);
        author = dataManager.save(author);

        article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Glossary stub article");
        article.setAuthor(author);
        article.setState(ArticleState.DRAFT);
        article = dataManager.save(article);
    }

    @AfterEach
    void tearDown() {
        if (office != null) {
            TestEventCleanup.deleteForOffices(dataManager, List.of(office));
        }
        if (article != null) {
            dataManager.remove(article);
        }
        if (author != null) {
            dataManager.remove(author);
        }
        if (office != null) {
            dataManager.remove(office);
        }
    }

    @Test
    void completesForValidArticle() throws Exception {
        handler.handle(context(article.getId(), office.getId(), "pi-1", "stGlossary"));
    }

    @Test
    void stApplyApprovesPendingEntry() throws Exception {
        Dictionary dictionary = dataManager.create(Dictionary.class);
        dictionary.setOffice(office);
        dictionary.setKind(DictionaryKind.GLOSSARY);
        dictionary.setName("Glossary");
        dictionary = dataManager.save(dictionary);
        DictionaryEntry entry = dataManager.create(DictionaryEntry.class);
        entry.setDictionary(dictionary);
        entry.setOffice(office);
        entry.setTerm("ApplyTerm");
        entry.setStatus(DictionaryEntryStatus.PENDING_REVIEW);
        entry = dataManager.save(entry);

        handler.handle(stApplyContext(entry.getId(), office.getId(), author.getId()));

        DictionaryEntry reloaded = dataManager.load(DictionaryEntry.class).id(entry.getId()).one();
        assertThat(reloaded.getStatus()).isEqualTo(DictionaryEntryStatus.APPROVED);

        dataManager.load(com.digitilius.editoriallab.entity.GlossaryDecision.class)
                .query("select d from editlab_GlossaryDecision d where d.entry.id = :entryId")
                .parameter("entryId", entry.getId())
                .list()
                .forEach(dataManager::remove);
        dataManager.remove(reloaded);
        dataManager.remove(dictionary);
    }

    @Test
    void wrongOfficeIsPermanent() {
        EditorialOffice other = dataManager.create(EditorialOffice.class);
        other.setName("Other");
        other.setSlug("other-" + System.nanoTime());
        EditorialOffice savedOther = dataManager.save(other);
        UUID otherId = savedOther.getId();
        try {
            assertThatThrownBy(() -> handler.handle(context(article.getId(), otherId, "pi-1", "stGlossary")))
                    .isInstanceOf(ExternalJobPermanentFailureException.class);
        } finally {
            dataManager.remove(savedOther);
        }
    }

    private ExternalJobContext context(UUID articleId, UUID officeId, String processInstanceId, String elementId) {
        EngineExternalJob job = new EngineExternalJob(
                "job-glossary",
                elementId,
                processInstanceId,
                "ex-1",
                officeId.toString(),
                3,
                List.of(new EngineExternalJob.RestVariable(
                        TranslationCycleProcess.VAR_ARTICLE_ID, "string", articleId.toString())));
        return new ExternalJobContextImpl(job, workerProperties);
    }

    private ExternalJobContext stApplyContext(UUID entryId, UUID officeId, UUID membershipId) {
        EngineExternalJob job = new EngineExternalJob(
                "job-apply",
                GlossaryTermApprovalProcess.ELEMENT_ST_APPLY,
                "pi-apply",
                "ex-2",
                officeId.toString(),
                3,
                List.of(
                        new EngineExternalJob.RestVariable(
                                GlossaryTermApprovalProcess.VAR_ENTRY_ID, "string", entryId.toString()),
                        new EngineExternalJob.RestVariable(
                                GlossaryTermApprovalProcess.VAR_DECISION_RATIONALE, "string", "ok"),
                        new EngineExternalJob.RestVariable(
                                GlossaryTermApprovalProcess.VAR_DECIDED_BY_MEMBERSHIP_ID,
                                "string",
                                membershipId.toString()),
                        new EngineExternalJob.RestVariable(
                                GlossaryTermApprovalProcess.VAR_SOURCE_TASK_ID, "string", "task-1")));
        return new ExternalJobContextImpl(job, workerProperties);
    }
}