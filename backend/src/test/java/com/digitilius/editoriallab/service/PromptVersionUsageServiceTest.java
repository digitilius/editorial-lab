// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.AuthorKind;
import com.digitilius.editoriallab.entity.ChatMessage;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckRunStatus;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.ModelConnection;
import com.digitilius.editoriallab.entity.Prompt;
import com.digitilius.editoriallab.entity.PromptPurpose;
import com.digitilius.editoriallab.entity.PromptStatus;
import com.digitilius.editoriallab.entity.PromptVersion;
import com.digitilius.editoriallab.entity.Purpose;
import com.digitilius.editoriallab.entity.RunScope;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.UsageKind;
import com.digitilius.editoriallab.entity.UsageRecord;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.VersionReason;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.security.SystemAuthenticator;
import io.jmix.core.security.UserRepository;
import io.jmix.data.PersistenceHints;
import online.digitilius.llmconnection.entity.LlmConnection;
import online.digitilius.llmconnection.entity.LlmConnectionPurpose;
import online.digitilius.llmconnection.entity.LlmProviders;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class PromptVersionUsageServiceTest {

    private static final String SAMPLE_DOCUMENT = "{\"schemaVersion\":1}";
    private static final String SAMPLE_HASH = "c".repeat(64);

    @Autowired
    PromptVersionUsageService promptVersionUsageService;

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    @Autowired
    SystemAuthenticator systemAuthenticator;

    private final List<BasicEntityRef> created = new ArrayList<>();

    private EditorialOffice office;
    private PromptVersion v1;
    private PromptVersion v2;
    private PromptVersion v3Unused;

    @BeforeEach
    void setUp() {
        User admin = (User) userRepository.loadUserByUsername("admin");

        office = save(dataManager.create(EditorialOffice.class), o -> {
            o.setName("Prompt usage test");
            o.setSlug("prompt-usage-" + System.nanoTime());
        });

        Membership membership = save(dataManager.create(Membership.class), m -> {
            m.setUser(admin);
            m.setOffice(office);
            m.setRole(MembershipRole.AUTHOR);
        });

        Article article = save(dataManager.create(Article.class), a -> {
            a.setOffice(office);
            a.setNumber(1L);
            a.setTitle("Usage article");
            a.setAuthor(membership);
            a.setSource(ArticleSource.PASTE);
        });

        TextVersion articleTextVersion = save(dataManager.create(TextVersion.class), tv -> {
            tv.setArticle(article);
            tv.setOffice(office);
            tv.setNumber(1);
            tv.setDocument(SAMPLE_DOCUMENT);
            tv.setPlainText("plain");
            tv.setHash(SAMPLE_HASH);
            tv.setReason(VersionReason.MANUAL);
            tv.setCommittedBy(membership);
        });

        CheckRun checkRun = save(dataManager.create(CheckRun.class), run -> {
            run.setArticle(article);
            run.setOffice(office);
            run.setTextVersion(articleTextVersion);
            run.setCheckType(CheckType.FACTS);
            run.setScope(RunScope.FULL);
            run.setStatus(CheckRunStatus.DONE);
            run.setStartedAt(OffsetDateTime.parse("2026-01-10T12:00:00Z"));
        });

        Prompt prompt = save(dataManager.create(Prompt.class), p -> {
            p.setCode("usage.prompt." + System.nanoTime());
            p.setPurpose(PromptPurpose.CHECK);
        });

        v1 = saveVersion(prompt, 1, "v1 text", admin);
        v2 = saveVersion(prompt, 2, "v2 text", admin);
        v3Unused = saveVersion(prompt, 3, "unused", admin);

        ModelConnection connection = createPlatformConnection();

        saveUsageRecord(office, connection, checkRun, article, v1, 1);
        saveUsageRecord(office, connection, checkRun, article, v1, 2);

        save(dataManager.create(ChatMessage.class), message -> {
            message.setArticle(article);
            message.setOffice(office);
            message.setAuthorKind(AuthorKind.HUMAN);
            message.setText("chat on v1");
            message.setAt(OffsetDateTime.parse("2026-01-11T10:00:00Z"));
            message.setPromptVersion(v1);
        });

        save(dataManager.create(ChatMessage.class), message -> {
            message.setArticle(article);
            message.setOffice(office);
            message.setAuthorKind(AuthorKind.AGENT);
            message.setText("chat on v2");
            message.setAt(OffsetDateTime.parse("2026-01-11T11:00:00Z"));
            message.setPromptVersion(v2);
        });
    }

    @Test
    void loadUsageFiltersByPromptVersion() {
        PromptVersionUsage v1Usage = promptVersionUsageService.loadUsage(v1.getId());
        assertThat(v1Usage.checkRuns()).hasSize(1);
        assertThat(v1Usage.chatMessages()).hasSize(1);
        assertThat(v1Usage.isEmpty()).isFalse();

        PromptVersionUsage v2Usage = promptVersionUsageService.loadUsage(v2.getId());
        assertThat(v2Usage.checkRuns()).isEmpty();
        assertThat(v2Usage.chatMessages()).hasSize(1);
        assertThat(v2Usage.chatMessages().getFirst().textExcerpt()).isEqualTo("chat on v2");

        PromptVersionUsage unused = promptVersionUsageService.loadUsage(v3Unused.getId());
        assertThat(unused.isEmpty()).isTrue();
    }

    @AfterEach
    void tearDown() {
        for (int i = created.size() - 1; i >= 0; i--) {
            removeFresh(created.get(i).entityClass(), created.get(i).id());
        }
        created.clear();
    }

    private PromptVersion saveVersion(Prompt prompt, int number, String text, User author) {
        return save(dataManager.create(PromptVersion.class), version -> {
            version.setPrompt(prompt);
            version.setNumber(number);
            version.setText(text);
            version.setStatus(PromptStatus.DRAFT);
            version.setAuthor(author);
        });
    }

    private void saveUsageRecord(
            EditorialOffice office,
            ModelConnection connection,
            CheckRun checkRun,
            Article article,
            PromptVersion promptVersion,
            int attempt
    ) {
        save(dataManager.create(UsageRecord.class), record -> {
            record.setOffice(office);
            record.setConnection(connection);
            record.setRun(checkRun);
            record.setArticle(article);
            record.setOwnKey(false);
            record.setKind(UsageKind.TOKENS);
            record.setInputTokens(1);
            record.setOutputTokens(1);
            record.setSearchCalls(0);
            record.setAt(OffsetDateTime.parse("2026-01-10T12:30:00Z"));
            record.setPurpose(Purpose.CHECK);
            record.setPromptVersion(promptVersion);
            record.setAttempt(attempt);
            record.setEstimated(false);
        });
    }

    private ModelConnection createPlatformConnection() {
        LlmConnection llmConnection = systemAuthenticator.withSystem(() -> {
            LlmConnection llm = dataManager.create(LlmConnection.class);
            llm.setCode("usage-test-llm-" + System.nanoTime());
            llm.setName("Usage test LLM");
            llm.setProvider(LlmProviders.OPENAI_COMPATIBLE);
            llm.setPurpose(LlmConnectionPurpose.CHAT);
            llm.setEnabled(true);
            llm.setApiKey("sk-test-key-not-real");
            llm.setChatModel("gpt-4o-mini");
            return dataManager.save(llm);
        });
        track(LlmConnection.class, llmConnection.getId());

        return save(dataManager.create(ModelConnection.class), mc -> {
            mc.setLlmConnection(llmConnection);
            mc.setActive(true);
        });
    }

    private <T> T save(T entity, java.util.function.Consumer<T> initializer) {
        initializer.accept(entity);
        T saved = dataManager.save(entity);
        if (saved instanceof com.digitilius.editoriallab.entity.BasicEntity basic && basic.getId() != null) {
            track(saved.getClass(), basic.getId());
        }
        return saved;
    }

    private void track(Class<?> entityClass, java.util.UUID id) {
        created.add(new BasicEntityRef(entityClass, id));
    }

    private void removeFresh(Class<?> entityClass, java.util.UUID id) {
        if (id == null) {
            return;
        }
        if (entityClass == LlmConnection.class) {
            systemAuthenticator.withSystem(() -> {
                dataManager.load(entityClass).id(id).optional().ifPresent(dataManager::remove);
                return null;
            });
            return;
        }
        dataManager.load(entityClass).id(id).optional().ifPresent(loaded -> {
            if (loaded instanceof Article article && article.getCurrentVersion() != null) {
                article.setCurrentVersion(null);
                dataManager.save(article);
            }
            dataManager.save(new SaveContext()
                    .removing(loaded)
                    .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
        });
    }

    private record BasicEntityRef(Class<?> entityClass, java.util.UUID id) {
    }
}
