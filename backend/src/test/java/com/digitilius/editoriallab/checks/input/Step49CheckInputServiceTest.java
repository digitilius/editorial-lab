// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.input;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import com.digitilius.editoriallab.checks.model.CheckInput;
import com.digitilius.editoriallab.checks.model.SourceDocText;
import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.document.NormalizedDocument;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.Prompt;
import com.digitilius.editoriallab.entity.PromptPurpose;
import com.digitilius.editoriallab.entity.PromptStatus;
import com.digitilius.editoriallab.entity.PromptVersion;
import com.digitilius.editoriallab.entity.RunScope;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.VersionReason;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import com.digitilius.editoriallab.llm.PromptNotApprovedException;
import com.digitilius.editoriallab.llm.PromptRegistry;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import io.jmix.core.security.UserRepository;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@Import(Step49CheckInputServiceTest.FakeSourcesConfig.class)
class Step49CheckInputServiceTest {

    @Autowired
    CheckInputService checkInputService;

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    @Autowired
    DocumentProcessor documentProcessor;

    EditorialOffice office;

    @AfterEach
    void tearDown() {
        if (office != null && office.getId() != null) {
            String byOffice = " where x.office.id = :officeId";
            removeAll(CheckRun.class, "select x from editlab_CheckRun x" + byOffice);
            TestEventCleanup.deleteForOffices(dataManager, List.of(office));
            removeAll(TextVersion.class, "select x from editlab_TextVersion x" + byOffice);
            removeAll(Article.class, "select x from editlab_Article x" + byOffice);
            removeAll(Membership.class, "select x from editlab_Membership x" + byOffice);
            removeAll(PromptVersion.class, "select x from editlab_PromptVersion x where x.prompt.office.id = :officeId");
            removeAll(Prompt.class, "select x from editlab_Prompt x" + byOffice);
            dataManager.load(EditorialOffice.class).id(office.getId()).optional().ifPresent(dataManager::remove);
        }
        office = null;
    }

    private <T> void removeAll(Class<T> type, String jpql) {
        dataManager.load(type)
                .query(jpql)
                .parameter("officeId", office.getId())
                .list()
                .forEach(entity -> dataManager.save(new SaveContext()
                        .removing(entity)
                        .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
    }

    @Test
    void buildFillsSourcesAndLeavesPromptsEmpty() throws Exception {
        User admin = (User) userRepository.loadUserByUsername("admin");
        NormalizedDocument normalized = documentProcessor.normalize(loadExampleDocument());

        office = dataManager.create(EditorialOffice.class);
        office.setName("Step49 sources");
        office.setSlug("step49-src-" + System.nanoTime());
        office = dataManager.save(office);

        Membership membership = dataManager.create(Membership.class);
        membership.setUser(admin);
        membership.setOffice(office);
        membership.setRole(MembershipRole.AUTHOR);
        membership = dataManager.save(membership);

        Article article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Step49 article");
        article.setAuthor(membership);
        article.setSource(ArticleSource.PASTE);
        article = dataManager.save(article);

        TextVersion textVersion = dataManager.create(TextVersion.class);
        textVersion.setArticle(article);
        textVersion.setOffice(office);
        textVersion.setNumber(1);
        textVersion.setDocument(normalized.json());
        textVersion.setPlainText(normalized.plainText());
        textVersion.setHash("d".repeat(64));
        textVersion.setReason(VersionReason.MANUAL);
        textVersion.setCommittedBy(membership);
        textVersion = dataManager.save(textVersion);

        CheckRun run = dataManager.create(CheckRun.class);
        run.setArticle(article);
        run.setOffice(office);
        run.setTextVersion(textVersion);
        run.setCheckType(CheckType.TYPOGRAPHY);
        run.setScope(RunScope.FULL);
        run = dataManager.save(run);

        CheckInput input = checkInputService.build(run.getId());
        assertThat(input.sources()).hasSize(1);
        assertThat(input.sources().getFirst().plainText()).isEqualTo("body");
        assertThat(input.prompts()).isEmpty();
    }

    @Test
    void tryResolvePromptsEmptySetDoesNotCallRegistry() throws PromptNotApprovedException {
        PromptRegistry registry = mock(PromptRegistry.class);
        CheckInputService service = new CheckInputService(
                mock(DataManager.class),
                mock(DocumentProcessor.class),
                mock(OfficeRulesLoader.class),
                (articleId, textVersionId) -> List.of(),
                registry);

        Map<String, ?> map = service.tryResolvePrompts(Set.of(), UUID.randomUUID());
        assertThat(map).isEmpty();
        verify(registry, never()).approved(any(), any());
    }

    @Test
    void tryResolvePromptsReturnsRefForApprovedVersion() throws PromptNotApprovedException {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = dataManager.create(EditorialOffice.class);
        office.setName("Step49 prompts");
        office.setSlug("step49-pr-" + System.nanoTime());
        office = dataManager.save(office);

        Prompt prompt = dataManager.create(Prompt.class);
        prompt.setCode("check.step49");
        prompt.setPurpose(PromptPurpose.CHECK);
        prompt.setOffice(office);
        prompt = dataManager.save(prompt);

        PromptVersion version = dataManager.create(PromptVersion.class);
        version.setPrompt(prompt);
        version.setNumber(1);
        version.setText("approved");
        version.setModel("gpt-test");
        version.setStatus(PromptStatus.APPROVED);
        version.setAuthor(admin);
        version = dataManager.save(version);

        var resolved = checkInputService.tryResolvePrompts(Set.of("check.step49"), office.getId());
        assertThat(resolved).containsKey("check.step49");
        assertThat(resolved.get("check.step49").promptVersionId()).isEqualTo(version.getId());
        assertThat(resolved.get("check.step49").model()).isEqualTo("gpt-test");
    }

    @Test
    void tryResolvePromptsReturnsNullWhenNotApproved() {
        office = dataManager.create(EditorialOffice.class);
        office.setName("Step49 missing");
        office.setSlug("step49-miss-" + System.nanoTime());
        office = dataManager.save(office);

        assertThat(checkInputService.tryResolvePrompts(Set.of("missing.code"), office.getId())).isNull();
    }

    @TestConfiguration
    static class FakeSourcesConfig {

        @Bean
        @Primary
        SourceDocTextProvider fakeSourceDocTextProvider() {
            return (articleId, textVersionId) ->
                    List.of(new SourceDocText(UUID.randomUUID(), "Title", "body"));
        }
    }

    private String loadExampleDocument() throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/documents/document-example.json")) {
            assertThat(in).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}