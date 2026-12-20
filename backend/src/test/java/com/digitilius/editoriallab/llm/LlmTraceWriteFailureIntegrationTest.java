// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.ModelConnection;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.Prompt;
import com.digitilius.editoriallab.entity.PromptPurpose;
import com.digitilius.editoriallab.entity.PromptStatus;
import com.digitilius.editoriallab.entity.PromptVersion;
import com.digitilius.editoriallab.entity.Purpose;
import com.digitilius.editoriallab.entity.User;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;

@SpringBootTest
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
@Import(LlmTraceWriteFailureIntegrationTest.GatewayTestConfig.class)
class LlmTraceWriteFailureIntegrationTest {

    static final ScriptedModelInvoker FAKE_INVOKER = new ScriptedModelInvoker();

    @Autowired
    LlmGateway llmGateway;

    @Autowired
    DataManager dataManager;

    @Autowired
    SystemAuthenticator systemAuthenticator;

    @Autowired
    UserRepository userRepository;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @MockitoBean
    LlmTraceWriter llmTraceWriter;

    EditorialOffice office;
    OfficeSettings officeSettings;
    ModelConnection modelConnection;
    LlmConnection llmConnection;
    Prompt prompt;

    private ListAppender<ILoggingEvent> usageLogAppender;

    @BeforeEach
    void setUp() {
        FAKE_INVOKER.reset();
        doThrow(new RuntimeException("trace db down"))
                .when(llmTraceWriter)
                .write(any(), any(), any(), anyInt(), any(), any(), any(), any());

        Logger logger = (Logger) LoggerFactory.getLogger(UsageRecordWriter.class);
        usageLogAppender = new ListAppender<>();
        usageLogAppender.start();
        logger.addAppender(usageLogAppender);
    }

    @AfterEach
    void tearDown() {
        Logger logger = (Logger) LoggerFactory.getLogger(UsageRecordWriter.class);
        logger.detachAppender(usageLogAppender);

        if (office != null) {
            jdbcTemplate.update("delete from EDITLAB_LLM_TRACE where OFFICE_ID = ?", office.getId());
            jdbcTemplate.update("delete from EDITLAB_USAGE_RECORD where OFFICE_ID = ?", office.getId());
        }
        TestEventCleanup.deleteForOffices(dataManager, office != null ? List.of(office) : List.of());
        if (officeSettings != null) {
            remove(officeSettings);
        }
        if (modelConnection != null) {
            remove(modelConnection);
        }
        if (prompt != null) {
            jdbcTemplate.update("delete from EDITLAB_PROMPT_VERSION where PROMPT_ID = ?", prompt.getId());
            jdbcTemplate.update("delete from EDITLAB_PROMPT where ID = ?", prompt.getId());
        }
        if (office != null) {
            remove(office);
        }
        if (llmConnection != null) {
            systemAuthenticator.runWithSystem(() -> dataManager.load(LlmConnection.class)
                    .id(llmConnection.getId())
                    .optional()
                    .ifPresent(loaded -> dataManager.save(new SaveContext()
                            .removing(loaded)
                            .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true))));
        }
        Mockito.reset(llmTraceWriter);
    }

    @Test
    void traceWriteFailureDoesNotFailGatewayCall() throws LlmException {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = saveOffice();
        llmConnection = saveLlmConnection();
        modelConnection = saveModelConnection(office, llmConnection, OffsetDateTime.parse("2026-02-01T12:00:00+03:00"));
        officeSettings = saveOfficeSettings(office, modelConnection);
        officeSettings.setLlmTraceEnabled(true);
        officeSettings = systemAuthenticator.withSystem(() -> dataManager.save(officeSettings));
        prompt = savePrompt(office);
        saveApprovedVersion(prompt, admin, "Echo {{x}}");

        FAKE_INVOKER.thenReturn("still-ok", 1, 1);

        CallContext ctx = new CallContext(office.getId(), null, null, null, null, Purpose.CHECK, "trace-fail");
        LlmRequest<String> req =
                new LlmRequest<>(prompt.getCode(), Map.of("x", "value"), List.of(), String.class, null, null, null);
        LlmResult<String> result = llmGateway.call(ctx, req);
        assertThat(result.value()).isEqualTo("still-ok");

        String logs = usageLogAppender.list.stream()
                .map(ILoggingEvent::getFormattedMessage)
                .reduce("", String::concat);
        assertThat(logs).contains("event=llmTraceWriteFailed");
        assertThat(logs).doesNotContain("still-ok");
        assertThat(logs).doesNotContain("Echo");
    }

    @TestConfiguration
    static class GatewayTestConfig {

        @Bean
        @Primary
        ModelInvoker modelInvoker() {
            return FAKE_INVOKER;
        }

        @Bean
        @Primary
        Sleeper testSleeper() {
            return duration -> {};
        }
    }

    private EditorialOffice saveOffice() {
        EditorialOffice created = dataManager.create(EditorialOffice.class);
        created.setName("Trace failure office");
        created.setSlug("trace-fail-" + System.nanoTime());
        return dataManager.save(created);
    }

    private LlmConnection saveLlmConnection() {
        return systemAuthenticator.withSystem(() -> {
            LlmConnection created = dataManager.create(LlmConnection.class);
            created.setCode("trace-fail-" + System.nanoTime());
            created.setName("Trace fail");
            created.setEnabled(true);
            created.setProvider(LlmProviders.OPENAI_COMPATIBLE);
            created.setPurpose(LlmConnectionPurpose.CHAT);
            created.setApiKey("sk-test");
            created.setChatModel("gpt-4o-mini");
            return dataManager.save(created);
        });
    }

    private ModelConnection saveModelConnection(
            EditorialOffice officeEntity, LlmConnection llm, OffsetDateTime createdDate) {
        ModelConnection created = dataManager.create(ModelConnection.class);
        created.setOffice(officeEntity);
        created.setLlmConnection(llm);
        created.setActive(true);
        created = dataManager.save(created);
        created.setCreatedDate(createdDate);
        return dataManager.save(created);
    }

    private OfficeSettings saveOfficeSettings(EditorialOffice officeEntity, ModelConnection connection) {
        OfficeSettings settings = dataManager.create(OfficeSettings.class);
        settings.setOffice(officeEntity);
        settings.setDefaultModelConnection(connection);
        return dataManager.save(settings);
    }

    private Prompt savePrompt(EditorialOffice officeEntity) {
        Prompt created = dataManager.create(Prompt.class);
        created.setCode("trace.fail." + System.nanoTime());
        created.setPurpose(PromptPurpose.CHECK);
        created.setOffice(officeEntity);
        return dataManager.save(created);
    }

    private PromptVersion saveApprovedVersion(Prompt promptEntity, User admin, String text) {
        PromptVersion version = dataManager.create(PromptVersion.class);
        version.setPrompt(promptEntity);
        version.setNumber(1);
        version.setText(text);
        version.setStatus(PromptStatus.APPROVED);
        version.setAuthor(admin);
        return dataManager.save(version);
    }

    private void remove(Object entity) {
        if (entity == null) {
            return;
        }
        if (entity instanceof com.digitilius.editoriallab.entity.BasicEntity basic && basic.getId() != null) {
            dataManager.load(entity.getClass()).id(basic.getId()).optional().ifPresent(loaded ->
                    dataManager.save(new SaveContext()
                            .removing(loaded)
                            .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
        }
    }
}