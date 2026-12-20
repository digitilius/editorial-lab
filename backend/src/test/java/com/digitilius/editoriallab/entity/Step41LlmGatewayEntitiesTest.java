// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.security.SystemAuthenticator;
import io.jmix.core.security.UserRepository;
import io.jmix.data.PersistenceHints;
import online.digitilius.llmconnection.entity.LlmConnection;
import online.digitilius.llmconnection.entity.LlmConnectionPurpose;
import online.digitilius.llmconnection.entity.LlmProviders;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class Step41LlmGatewayEntitiesTest {

    private static final String SAMPLE_DOCUMENT = "{\"schemaVersion\":1}";
    private static final String SAMPLE_HASH = "b".repeat(64);

    @Autowired
    DataManager dataManager;

    @Autowired
    SystemAuthenticator systemAuthenticator;

    @Autowired
    UserRepository userRepository;

    @Autowired
    JdbcTemplate jdbcTemplate;

    EditorialOffice office;
    Membership membership;
    Article article;
    TextVersion textVersion;
    LlmConnection llmConnection;
    ModelConnection modelConnection;
    Prompt prompt;
    PromptVersion promptVersion;
    CheckRun checkRun;
    UsageRecord usageRecord;
    LlmTrace llmTrace;

    @Test
    void savesAndLoadsLlmGatewayEntities() {
        User admin = (User) userRepository.loadUserByUsername("admin");
        OffsetDateTime at = OffsetDateTime.parse("2026-02-01T12:00:00+03:00");

        office = dataManager.create(EditorialOffice.class);
        office.setName("LLM gateway test office");
        office.setSlug("llm-gateway-test-" + System.nanoTime());
        office = dataManager.save(office);

        membership = dataManager.create(Membership.class);
        membership.setUser(admin);
        membership.setOffice(office);
        membership.setRole(MembershipRole.EDITOR);
        membership = dataManager.save(membership);

        llmConnection = systemAuthenticator.withSystem(() -> {
            LlmConnection connection = dataManager.create(LlmConnection.class);
            connection.setCode("test-llm-" + System.nanoTime());
            connection.setName("Test LLM");
            connection.setEnabled(true);
            connection.setProvider(LlmProviders.OPENAI_COMPATIBLE);
            connection.setPurpose(LlmConnectionPurpose.CHAT);
            connection.setApiKey("sk-test-key-not-real");
            connection.setChatModel("gpt-4o-mini");
            return dataManager.save(connection);
        });

        modelConnection = dataManager.create(ModelConnection.class);
        modelConnection.setOffice(office);
        modelConnection.setLlmConnection(llmConnection);
        modelConnection.setSupportsWebSearch(true);
        modelConnection.setActive(true);
        modelConnection = dataManager.save(modelConnection);

        prompt = dataManager.create(Prompt.class);
        prompt.setCode("check.style_stamps");
        prompt.setPurpose(PromptPurpose.CHECK);
        prompt.setOffice(office);
        prompt.setCheckType(CheckType.STYLE);
        prompt.setDescription("Style stamps check");
        prompt = dataManager.save(prompt);

        promptVersion = dataManager.create(PromptVersion.class);
        promptVersion.setPrompt(prompt);
        promptVersion.setNumber(1);
        promptVersion.setText("Review style: {{document}}");
        promptVersion.setModel("gpt-4o-mini");
        promptVersion.setParams("{\"temperature\":0.2}");
        promptVersion.setStatus(PromptStatus.APPROVED);
        promptVersion.setAuthor(admin);
        promptVersion.setApprovedAt(at);
        promptVersion = dataManager.save(promptVersion);

        article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("LLM usage article");
        article.setAuthor(membership);
        article.setSource(ArticleSource.PASTE);
        article = dataManager.save(article);

        textVersion = dataManager.create(TextVersion.class);
        textVersion.setArticle(article);
        textVersion.setOffice(office);
        textVersion.setNumber(1);
        textVersion.setDocument(SAMPLE_DOCUMENT);
        textVersion.setPlainText("plain");
        textVersion.setHash(SAMPLE_HASH);
        textVersion.setReason(VersionReason.MANUAL);
        textVersion.setCommittedBy(membership);
        textVersion = dataManager.save(textVersion);

        checkRun = dataManager.create(CheckRun.class);
        checkRun.setArticle(article);
        checkRun.setOffice(office);
        checkRun.setTextVersion(textVersion);
        checkRun.setCheckType(CheckType.STYLE);
        checkRun.setScope(RunScope.FULL);
        checkRun.setStatus(CheckRunStatus.DONE);
        checkRun = dataManager.save(checkRun);

        usageRecord = dataManager.create(UsageRecord.class);
        usageRecord.setOffice(office);
        usageRecord.setRun(checkRun);
        usageRecord.setArticle(article);
        usageRecord.setBlockId("block-1");
        usageRecord.setMembership(membership);
        usageRecord.setConnection(modelConnection);
        usageRecord.setOwnKey(false);
        usageRecord.setKind(UsageKind.TOKENS);
        usageRecord.setInputTokens(100);
        usageRecord.setOutputTokens(50);
        usageRecord.setPurpose(Purpose.CHECK);
        usageRecord.setPromptVersion(promptVersion);
        usageRecord.setAt(at);
        usageRecord = dataManager.save(usageRecord);

        llmTrace = dataManager.create(LlmTrace.class);
        llmTrace.setOffice(office);
        llmTrace.setUsageRecord(usageRecord);
        llmTrace.setCorrelationId("corr-1");
        llmTrace.setPromptVersion(promptVersion);
        llmTrace.setModel("gpt-4o-mini");
        llmTrace.setRequest("request body");
        llmTrace.setResponse("response body");
        llmTrace.setAt(at);
        llmTrace = dataManager.save(llmTrace);

        ModelConnection loadedConnection =
                dataManager.load(ModelConnection.class).id(modelConnection.getId()).one();
        assertThat(loadedConnection.getLlmConnection().getId()).isEqualTo(llmConnection.getId());
        assertThat(loadedConnection.getSupportsWebSearch()).isTrue();
        assertThat(loadedConnection.getCreatedBy()).isNotBlank();

        PromptVersion loadedVersion =
                dataManager.load(PromptVersion.class).id(promptVersion.getId()).one();
        assertThat(loadedVersion.getStatus()).isEqualTo(PromptStatus.APPROVED);
        assertThat(loadedVersion.getParams()).contains("temperature");

        UsageRecord loadedUsage =
                dataManager.load(UsageRecord.class).id(usageRecord.getId()).one();
        assertThat(loadedUsage.getPurpose()).isEqualTo(Purpose.CHECK);
        assertThat(loadedUsage.getConnection().getId()).isEqualTo(modelConnection.getId());

        LlmTrace loadedTrace = dataManager.load(LlmTrace.class).id(llmTrace.getId()).one();
        assertThat(loadedTrace.getUsageRecord().getId()).isEqualTo(usageRecord.getId());
    }

    @Test
    void rejectsDuplicateConstraints() {
        User admin = (User) userRepository.loadUserByUsername("admin");

        office = dataManager.create(EditorialOffice.class);
        office.setName("Constraint test office");
        office.setSlug("llm-constraint-" + System.nanoTime());
        office = dataManager.save(office);

        LlmConnection firstLlm = createLlmConnection("dup-llm-a");
        LlmConnection secondLlm = createLlmConnection("dup-llm-b");

        modelConnection = dataManager.create(ModelConnection.class);
        modelConnection.setOffice(office);
        modelConnection.setLlmConnection(firstLlm);
        modelConnection = dataManager.save(modelConnection);

        ModelConnection duplicateLlmBinding = dataManager.create(ModelConnection.class);
        duplicateLlmBinding.setOffice(office);
        duplicateLlmBinding.setLlmConnection(firstLlm);
        assertThatThrownBy(() -> dataManager.save(duplicateLlmBinding)).isInstanceOf(Exception.class);

        prompt = dataManager.create(Prompt.class);
        prompt.setCode("writer.draft");
        prompt.setPurpose(PromptPurpose.WRITER);
        prompt.setOffice(office);
        prompt = dataManager.save(prompt);

        Prompt duplicateCodePrompt = dataManager.create(Prompt.class);
        duplicateCodePrompt.setCode("writer.draft");
        duplicateCodePrompt.setPurpose(PromptPurpose.WRITER);
        duplicateCodePrompt.setOffice(office);
        assertThatThrownBy(() -> dataManager.save(duplicateCodePrompt)).isInstanceOf(Exception.class);

        promptVersion = dataManager.create(PromptVersion.class);
        promptVersion.setPrompt(prompt);
        promptVersion.setNumber(1);
        promptVersion.setText("v1");
        promptVersion.setStatus(PromptStatus.DRAFT);
        promptVersion.setAuthor(admin);
        promptVersion = dataManager.save(promptVersion);

        PromptVersion duplicateNumber = dataManager.create(PromptVersion.class);
        duplicateNumber.setPrompt(prompt);
        duplicateNumber.setNumber(1);
        duplicateNumber.setText("v1 again");
        duplicateNumber.setStatus(PromptStatus.DRAFT);
        duplicateNumber.setAuthor(admin);
        assertThatThrownBy(() -> dataManager.save(duplicateNumber)).isInstanceOf(Exception.class);

        // Keep second LLM row out of FK violations during teardown.
        systemAuthenticator.withSystem(() -> dataManager.save(secondLlm));
    }

    private LlmConnection createLlmConnection(String codeSuffix) {
        return systemAuthenticator.withSystem(() -> {
            LlmConnection connection = dataManager.create(LlmConnection.class);
            connection.setCode(codeSuffix + "-" + System.nanoTime());
            connection.setName("LLM " + codeSuffix);
            connection.setEnabled(true);
            connection.setProvider(LlmProviders.OPENAI_COMPATIBLE);
            connection.setPurpose(LlmConnectionPurpose.CHAT);
            connection.setApiKey("sk-test-key-not-real");
            connection.setChatModel("gpt-4o-mini");
            return dataManager.save(connection);
        });
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.deleteForOffices(dataManager, office != null ? List.of(office) : List.of());
        removeFresh(llmTrace);
        removeFresh(usageRecord);
        removeFresh(checkRun);
        removeFresh(textVersion);
        if (article != null) {
            dataManager.load(Article.class).id(article.getId()).optional().ifPresent(reloaded -> {
                if (reloaded.getCurrentVersion() != null) {
                    reloaded.setCurrentVersion(null);
                    dataManager.save(reloaded);
                }
            });
        }
        removeFresh(article);
        removeFresh(promptVersion);
        removeFresh(prompt);
        removeFresh(modelConnection);
        removeFresh(membership);
        removeFresh(office);
        systemAuthenticator.withSystem(() -> jdbcTemplate.update("delete from LLM_MODEL_CONNECTION"));
    }

    private void removeFresh(Object entity) {
        if (entity == null) {
            return;
        }
        if (entity instanceof BasicEntity basic && basic.getId() != null) {
            dataManager.load(entity.getClass()).id(basic.getId()).optional().ifPresent(loaded ->
                    dataManager.save(new SaveContext()
                            .removing(loaded)
                            .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
            return;
        }
        if (entity instanceof LlmConnection connection && connection.getId() != null) {
            systemAuthenticator.runWithSystem(() ->
                    dataManager.load(LlmConnection.class).id(connection.getId()).optional().ifPresent(loaded ->
                            dataManager.save(new SaveContext()
                                    .removing(loaded)
                                    .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true))));
        }
    }
}