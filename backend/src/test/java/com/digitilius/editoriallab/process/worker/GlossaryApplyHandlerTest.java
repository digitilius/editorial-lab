// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.process.EngineExternalJob;
import com.digitilius.editoriallab.process.TranslationCycleProcess;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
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
        dataManager.remove(article);
        dataManager.remove(author);
        dataManager.remove(office);
    }

    @Test
    void completesForValidArticle() throws Exception {
        handler.handle(context(article.getId(), office.getId(), "pi-1"));
    }

    @Test
    void wrongOfficeIsPermanent() {
        EditorialOffice other = dataManager.create(EditorialOffice.class);
        other.setName("Other");
        other.setSlug("other-" + System.nanoTime());
        EditorialOffice savedOther = dataManager.save(other);
        UUID otherId = savedOther.getId();
        try {
            assertThatThrownBy(() -> handler.handle(context(article.getId(), otherId, "pi-1")))
                    .isInstanceOf(ExternalJobPermanentFailureException.class);
        } finally {
            dataManager.remove(savedOther);
        }
    }

    private ExternalJobContext context(UUID articleId, UUID officeId, String processInstanceId) {
        EngineExternalJob job = new EngineExternalJob(
                "job-glossary",
                "stGlossary",
                processInstanceId,
                "ex-1",
                officeId.toString(),
                3,
                List.of(new EngineExternalJob.RestVariable(
                        TranslationCycleProcess.VAR_ARTICLE_ID, "string", articleId.toString())));
        return new ExternalJobContextImpl(job, workerProperties);
    }
}