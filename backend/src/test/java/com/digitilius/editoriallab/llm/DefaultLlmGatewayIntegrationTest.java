// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.LlmTrace;
import com.digitilius.editoriallab.entity.ModelConnection;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.Prompt;
import com.digitilius.editoriallab.entity.PromptPurpose;
import com.digitilius.editoriallab.entity.PromptStatus;
import com.digitilius.editoriallab.entity.PromptVersion;
import com.digitilius.editoriallab.entity.Purpose;
import com.digitilius.editoriallab.entity.UsageRecord;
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
import online.digitilius.llmconnection.runtime.LlmStreamChunk;
import online.digitilius.llmconnection.runtime.LlmUsage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
@Import(DefaultLlmGatewayIntegrationTest.GatewayTestConfig.class)
class DefaultLlmGatewayIntegrationTest {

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

    EditorialOffice office;
    Prompt prompt;
    PromptVersion approved;
    ModelConnection modelConnection;
    LlmConnection llmConnection;
    OfficeSettings officeSettings;

    @BeforeEach
    void resetFakeInvoker() {
        FAKE_INVOKER.reset();
    }

    @AfterEach
    void tearDown() {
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
    }

    @Test
    void persistsUsageRecordForSuccessfulCall() throws LlmException {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = saveOffice();
        llmConnection = saveLlmConnection();
        modelConnection = saveModelConnection(office, llmConnection, OffsetDateTime.parse("2026-02-01T12:00:00+03:00"));
        officeSettings = saveOfficeSettings(office, modelConnection);
        prompt = savePrompt(office);
        approved = saveApprovedVersion(prompt, admin, "Echo {{x}}");

        FAKE_INVOKER.thenReturn("integration-ok", 11, 7);

        CallContext ctx = new CallContext(office.getId(), null, null, null, null, Purpose.CHECK, "integration-corr");
        LlmRequest<String> req =
                new LlmRequest<>(prompt.getCode(), Map.of("x", "value"), List.of(), String.class, null, null, null);

        LlmResult<String> result = llmGateway.call(ctx, req);
        assertThat(result.value()).isEqualTo("integration-ok");
        assertThat(result.promptVersionId()).isEqualTo(approved.getId());
        assertThat(result.connectionId()).isEqualTo(modelConnection.getId());

        List<UsageRecord> records = dataManager.load(UsageRecord.class)
                .query("select r from editlab_UsageRecord r where r.office.id = :officeId")
                .parameter("officeId", office.getId())
                .list();
        assertThat(records).hasSize(1);
        UsageRecord record = records.getFirst();
        assertThat(record.getAttempt()).isEqualTo(1);
        assertThat(record.getInputTokens()).isEqualTo(11);
        assertThat(record.getOutputTokens()).isEqualTo(7);
        assertThat(record.getEstimated()).isFalse();
        assertThat(record.getOwnKey()).isTrue();
        assertThat(record.getPromptVersion().getId()).isEqualTo(approved.getId());
    }

    @Test
    void persistsUsageRecordForSuccessfulStream() throws LlmException {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = saveOffice();
        llmConnection = saveLlmConnection();
        modelConnection = saveModelConnection(office, llmConnection, OffsetDateTime.parse("2026-02-01T12:00:00+03:00"));
        officeSettings = saveOfficeSettings(office, modelConnection);
        prompt = savePrompt(office);
        approved = saveApprovedVersion(prompt, admin, "Echo {{x}}");

        FAKE_INVOKER.thenStreamChunks(
                new LlmStreamChunk("a", null, null),
                new LlmStreamChunk("b", null, null),
                new LlmStreamChunk("", new LlmUsage(11, 7, null), "gpt-it"));

        CallContext ctx = new CallContext(office.getId(), null, null, null, null, Purpose.CHECK, "stream-corr");
        LlmRequest<String> req =
                new LlmRequest<>(prompt.getCode(), Map.of("x", "value"), List.of(), String.class, null, null, null);

        LlmStream stream = llmGateway.stream(ctx, req);
        LlmResult<String> result = stream.completion().block(Duration.ofSeconds(5));
        assertThat(result).isNotNull();
        assertThat(result.value()).isEqualTo("ab");
        assertThat(result.promptVersionId()).isEqualTo(approved.getId());
        assertThat(result.connectionId()).isEqualTo(modelConnection.getId());

        List<UsageRecord> records = dataManager.load(UsageRecord.class)
                .query("select r from editlab_UsageRecord r where r.office.id = :officeId")
                .parameter("officeId", office.getId())
                .list();
        assertThat(records).hasSize(1);
        UsageRecord record = records.getFirst();
        assertThat(record.getAttempt()).isEqualTo(1);
        assertThat(record.getInputTokens()).isEqualTo(11);
        assertThat(record.getOutputTokens()).isEqualTo(7);
        assertThat(record.getEstimated()).isFalse();
    }

    @Test
    void doesNotWriteTraceWhenDisabled() throws LlmException {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = saveOffice();
        llmConnection = saveLlmConnection();
        modelConnection = saveModelConnection(office, llmConnection, OffsetDateTime.parse("2026-02-01T12:00:00+03:00"));
        officeSettings = saveOfficeSettings(office, modelConnection);
        prompt = savePrompt(office);
        approved = saveApprovedVersion(prompt, admin, "Echo {{x}}");

        FAKE_INVOKER.thenReturn("no-trace", 1, 1);

        CallContext ctx = new CallContext(office.getId(), null, null, null, null, Purpose.CHECK, "trace-off");
        LlmRequest<String> req =
                new LlmRequest<>(prompt.getCode(), Map.of("x", "value"), List.of(), String.class, null, null, null);
        llmGateway.call(ctx, req);

        assertThat(countTraces()).isZero();
    }

    @Test
    void writesTraceWhenEnabled() throws LlmException {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = saveOffice();
        llmConnection = saveLlmConnection();
        modelConnection = saveModelConnection(office, llmConnection, OffsetDateTime.parse("2026-02-01T12:00:00+03:00"));
        officeSettings = saveOfficeSettings(office, modelConnection);
        enableTrace();
        prompt = savePrompt(office);
        approved = saveApprovedVersion(prompt, admin, "Echo {{x}}");

        FAKE_INVOKER.thenReturn("trace-ok", 1, 1);

        CallContext ctx = new CallContext(office.getId(), null, null, null, null, Purpose.CHECK, "trace-on");
        LlmRequest<String> req =
                new LlmRequest<>(prompt.getCode(), Map.of("x", "value"), List.of(), String.class, null, null, null);
        llmGateway.call(ctx, req);

        List<LlmTrace> traces = loadTraces();
        assertThat(traces).hasSize(1);
        LlmTrace trace = traces.getFirst();
        assertThat(trace.getUsageRecord()).isNotNull();
        assertThat(trace.getResponse()).isEqualTo("trace-ok");
        assertThat(trace.getRequest()).contains(LlmTraceWriter.MARKER_SYSTEM).contains(LlmTraceWriter.MARKER_USER);
        assertThat(trace.getModel()).isEqualTo("gpt-4o-mini");
    }

    @Test
    void streamWritesTraceWhenEnabled() throws LlmException {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = saveOffice();
        llmConnection = saveLlmConnection();
        modelConnection = saveModelConnection(office, llmConnection, OffsetDateTime.parse("2026-02-01T12:00:00+03:00"));
        officeSettings = saveOfficeSettings(office, modelConnection);
        enableTrace();
        prompt = savePrompt(office);
        approved = saveApprovedVersion(prompt, admin, "Echo {{x}}");

        FAKE_INVOKER.thenStreamChunks(
                new LlmStreamChunk("s", null, null),
                new LlmStreamChunk("", new LlmUsage(1, 1, null), "gpt-it"));

        CallContext ctx = new CallContext(office.getId(), null, null, null, null, Purpose.CHECK, "stream-trace");
        LlmRequest<String> req =
                new LlmRequest<>(prompt.getCode(), Map.of("x", "value"), List.of(), String.class, null, null, null);
        LlmStream stream = llmGateway.stream(ctx, req);
        stream.completion().block(Duration.ofSeconds(5));

        assertThat(loadTraces()).hasSize(1);
    }

    @Test
    void repairWritesTwoTracesWhenEnabled() throws LlmException {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = saveOffice();
        llmConnection = saveLlmConnection();
        modelConnection = saveModelConnection(office, llmConnection, OffsetDateTime.parse("2026-02-01T12:00:00+03:00"));
        officeSettings = saveOfficeSettings(office, modelConnection);
        enableTrace();
        prompt = savePrompt(office);
        approved = saveApprovedVersion(prompt, admin, "Return JSON");

        String schema = """
                {"type":"object","properties":{"ok":{"type":"boolean"}},"required":["ok"],"additionalProperties":false}
                """;
        FAKE_INVOKER.thenReturn("not-json", 1, 1);
        FAKE_INVOKER.thenReturn("{\"ok\":true}", 1, 1);

        CallContext ctx = new CallContext(office.getId(), null, null, null, null, Purpose.CHECK, "repair-trace");
        LlmRequest<Map> req = new LlmRequest<>(
                prompt.getCode(),
                Map.of(),
                List.of(),
                Map.class,
                new JsonSchema(schema),
                null,
                null);
        llmGateway.call(ctx, req);

        assertThat(loadTraces()).hasSize(2);
        assertThat(dataManager.load(UsageRecord.class)
                        .query("select r from editlab_UsageRecord r where r.office.id = :officeId")
                        .parameter("officeId", office.getId())
                        .list())
                .hasSize(2);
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
        created.setName("Gateway integration office");
        created.setSlug("gw-it-" + System.nanoTime());
        return dataManager.save(created);
    }

    private LlmConnection saveLlmConnection() {
        return systemAuthenticator.withSystem(() -> {
            LlmConnection created = dataManager.create(LlmConnection.class);
            created.setCode("gw-it-" + System.nanoTime());
            created.setName("GW IT");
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
        created.setCode("gw.integration." + System.nanoTime());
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

    private void enableTrace() {
        officeSettings.setLlmTraceEnabled(true);
        officeSettings = systemAuthenticator.withSystem(() -> dataManager.save(officeSettings));
    }

    private long countTraces() {
        return dataManager.loadValue(
                        "select count(t) from editlab_LlmTrace t where t.office.id = :officeId",
                        Long.class)
                .parameter("officeId", office.getId())
                .one();
    }

    private List<LlmTrace> loadTraces() {
        return dataManager.load(LlmTrace.class)
                .query("select t from editlab_LlmTrace t where t.office.id = :officeId order by t.at")
                .parameter("officeId", office.getId())
                .list();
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