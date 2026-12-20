// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Event;
import com.digitilius.editoriallab.entity.EventType;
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
import com.digitilius.jmixsse.SseEvent;
import com.digitilius.jmixsse.SseJournal;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.security.SystemAuthenticator;
import io.jmix.core.security.UserRepository;
import io.jmix.data.PersistenceHints;
import online.digitilius.llmconnection.LlmConnectionException;
import online.digitilius.llmconnection.entity.LlmConnection;
import online.digitilius.llmconnection.entity.LlmConnectionPurpose;
import online.digitilius.llmconnection.entity.LlmProviders;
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
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
@Import({
    DefaultLlmGatewayIntegrationTest.GatewayTestConfig.class,
    ByokKeyFailedEventIntegrationTest.DedupeTestConfig.class
})
class ByokKeyFailedEventIntegrationTest {

    static final ScriptedModelInvoker FAKE_INVOKER = DefaultLlmGatewayIntegrationTest.FAKE_INVOKER;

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

    @Autowired
    SseJournal sseJournal;

    @Autowired
    ObjectMapper objectMapper;

    EditorialOffice office;
    Prompt prompt;
    ModelConnection modelConnection;
    LlmConnection llmConnection;
    OfficeSettings officeSettings;
    ModelConnection platformModelConnection;
    LlmConnection platformLlmConnection;

    @BeforeEach
    void resetInvoker() {
    FAKE_INVOKER.reset();
    }

    @AfterEach
    void tearDown() {
    if (office != null) {
      jdbcTemplate.update("delete from EDITLAB_USAGE_RECORD where OFFICE_ID = ?", office.getId());
    }
    TestEventCleanup.deleteForOffices(dataManager, office != null ? List.of(office) : List.of());
    if (officeSettings != null) {
      remove(officeSettings);
    }
    if (platformModelConnection != null) {
      remove(platformModelConnection);
    }
    if (platformLlmConnection != null) {
      systemAuthenticator.runWithSystem(() -> dataManager.load(LlmConnection.class)
          .id(platformLlmConnection.getId())
          .optional()
          .ifPresent(loaded -> dataManager.save(new SaveContext()
              .removing(loaded)
              .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true))));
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
    void call401AppendsEventAndSseWithoutSecrets() throws Exception {
    seedOfficeAndPrompt();
    FAKE_INVOKER.thenFail(authFailure("secret-response-body"));

    CallContext ctx = new CallContext(office.getId(), null, null, null, null, Purpose.CHECK, "byok-call");
    LlmRequest<String> req =
        new LlmRequest<>(prompt.getCode(), Map.of("x", "val"), List.of(), String.class, null, null, null);

    assertThatThrownBy(() -> llmGateway.call(ctx, req)).isInstanceOf(ByokKeyFailedException.class);

    List<Event> events = loadByokEvents();
    assertThat(events).hasSize(1);
    Event event = events.getFirst();
    assertThat(event.getType()).isEqualTo(EventType.BYOK_KEY_FAILED);
    assertThat(event.getActor()).isNull();
    assertThat(event.getTargetType()).isEqualTo("ModelConnection");
    assertThat(event.getTargetId()).isEqualTo(modelConnection.getId());
    assertThat(event.getPayload()).doesNotContain("secret-response-body").doesNotContain("sk-test");

    SseEvent sse = latestByokSse();
    assertThat(sse.type()).isEqualTo(EventType.BYOK_KEY_FAILED.getId());
    assertThat(sse.topic()).isEqualTo("office:" + office.getId());
    JsonNode payload = objectMapper.readTree(sse.payload());
    assertThat(payload.path("modelConnectionId").asString()).isEqualTo(modelConnection.getId().toString());
    assertThat(sse.payload()).doesNotContain("secret-response-body").doesNotContain("sk-test");
    }

    @Test
    void stream401AppendsEventAndSse() throws Exception {
    seedOfficeAndPrompt();
    FAKE_INVOKER.thenStreamFail(authFailure("stream-body"));

    CallContext ctx = new CallContext(office.getId(), null, null, null, null, Purpose.CHECK, "byok-stream");
    LlmRequest<String> req =
        new LlmRequest<>(prompt.getCode(), Map.of("x", "val"), List.of(), String.class, null, null, null);

    LlmStream stream = llmGateway.stream(ctx, req);
    assertThatThrownBy(() -> stream.completion().block(Duration.ofSeconds(5)))
        .satisfies(ex -> assertThat(reactor.core.Exceptions.unwrap(ex)).isInstanceOf(ByokKeyFailedException.class));

    assertThat(loadByokEvents()).hasSize(1);
    assertThat(latestByokSse().type()).isEqualTo(EventType.BYOK_KEY_FAILED.getId());
    }

    @Test
    void platform401DoesNotAppendByokEvent() throws Exception {
    seedOfficeAndPrompt();
    modelConnection.setActive(false);
    modelConnection = dataManager.save(modelConnection);
    platformLlmConnection = saveLlmConnection();
    platformModelConnection = savePlatformModelConnection(platformLlmConnection);
    officeSettings.setDefaultModelConnection(platformModelConnection);
    officeSettings = dataManager.save(officeSettings);

    FAKE_INVOKER.thenFail(authFailure("platform"));

    CallContext ctx = new CallContext(office.getId(), null, null, null, null, Purpose.CHECK, "platform-401");
    LlmRequest<String> req =
        new LlmRequest<>(prompt.getCode(), Map.of("x", "val"), List.of(), String.class, null, null, null);

    assertThatThrownBy(() -> llmGateway.call(ctx, req))
        .isInstanceOf(LlmException.class)
        .satisfies(ex -> assertThat(((LlmException) ex).getCode()).isEqualTo(LlmErrorClassifier.PLATFORM_KEY_FAILED));
    assertThat(loadByokEvents()).isEmpty();
    }

    @Test
    void transient503DoesNotAppendByokEvent() {
    seedOfficeAndPrompt();
    FAKE_INVOKER.thenFail(httpError(503, "down"));

    CallContext ctx = new CallContext(office.getId(), null, null, null, null, Purpose.CHECK, "transient");
    LlmRequest<String> req =
        new LlmRequest<>(prompt.getCode(), Map.of("x", "val"), List.of(), String.class, null, null, null);

    assertThatThrownBy(() -> llmGateway.call(ctx, req)).isInstanceOf(LlmException.class);
    assertThat(loadByokEvents()).isEmpty();
    }

    @Test
    void dedupesSecondFailureWithinWindow() throws Exception {
    seedOfficeAndPrompt();
    FAKE_INVOKER.thenFail(authFailure("one"));
    FAKE_INVOKER.thenFail(authFailure("two"));

    CallContext ctx = new CallContext(office.getId(), null, null, null, null, Purpose.CHECK, "dedupe");
    LlmRequest<String> req =
        new LlmRequest<>(prompt.getCode(), Map.of("x", "val"), List.of(), String.class, null, null, null);

    assertThatThrownBy(() -> llmGateway.call(ctx, req)).isInstanceOf(ByokKeyFailedException.class);
    assertThatThrownBy(() -> llmGateway.call(ctx, req)).isInstanceOf(ByokKeyFailedException.class);
    assertThat(loadByokEvents()).hasSize(1);
    }

    @TestConfiguration
    static class DedupeTestConfig {

    @Bean
    @Primary
    ByokKeyFailedEventProperties shortByokDedupeWindow() {
      ByokKeyFailedEventProperties properties = new ByokKeyFailedEventProperties();
      properties.setDedupeWindow(Duration.ofMinutes(10));
      return properties;
    }
    }

    private void seedOfficeAndPrompt() {
    User admin = (User) userRepository.loadUserByUsername("admin");
    office = saveOffice();
    llmConnection = saveLlmConnection();
    modelConnection = saveModelConnection(office, llmConnection, OffsetDateTime.parse("2026-02-01T12:00:00+03:00"));
    officeSettings = saveOfficeSettings(office, modelConnection);
    prompt = savePrompt(office);
    saveApprovedVersion(prompt, admin, "Echo {{x}}");
    }

    private List<Event> loadByokEvents() {
    return dataManager.load(Event.class)
        .query("select e from editlab_Event e where e.office.id = :officeId and e.type = :type")
        .parameter("officeId", office.getId())
        .parameter("type", EventType.BYOK_KEY_FAILED.getId())
        .list();
    }

    private SseEvent latestByokSse() {
    return sseJournal.findAfter(-1, 10_000).stream()
        .filter(event -> EventType.BYOK_KEY_FAILED.getId().equals(event.type()))
        .reduce((first, second) -> second)
        .orElseThrow();
    }

    private static LlmConnectionException authFailure(String body) {
    return new LlmConnectionException("chatFailed", "x", httpError(401, body));
    }

    private static RestClientResponseException httpError(int status, String body) {
    return new RestClientResponseException(
        "error",
        status,
        HttpStatus.valueOf(status).getReasonPhrase(),
        new HttpHeaders(),
        body.getBytes(StandardCharsets.UTF_8),
        StandardCharsets.UTF_8);
    }

    private EditorialOffice saveOffice() {
    EditorialOffice created = dataManager.create(EditorialOffice.class);
    created.setName("BYOK event office");
    created.setSlug("byok-ev-" + System.nanoTime());
    return dataManager.save(created);
    }

    private LlmConnection saveLlmConnection() {
    return systemAuthenticator.withSystem(() -> {
      LlmConnection created = dataManager.create(LlmConnection.class);
      created.setCode("byok-ev-" + System.nanoTime());
      created.setName("BYOK IT");
      created.setEnabled(true);
      created.setProvider(LlmProviders.OPENAI_COMPATIBLE);
      created.setPurpose(LlmConnectionPurpose.CHAT);
      created.setApiKey("sk-test");
      created.setChatModel("gpt-4o-mini");
      return dataManager.save(created);
    });
    }

    private ModelConnection savePlatformModelConnection(LlmConnection llm) {
    ModelConnection created = dataManager.create(ModelConnection.class);
    created.setOffice(null);
    created.setLlmConnection(llm);
    created.setActive(true);
    return dataManager.save(created);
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
    created.setCode("byok.ev." + System.nanoTime());
    created.setPurpose(PromptPurpose.CHECK);
    created.setOffice(officeEntity);
    return dataManager.save(created);
    }

    private void saveApprovedVersion(Prompt promptEntity, User admin, String text) {
    PromptVersion version = dataManager.create(PromptVersion.class);
    version.setPrompt(promptEntity);
    version.setNumber(1);
    version.setText(text);
    version.setStatus(PromptStatus.APPROVED);
    version.setAuthor(admin);
    dataManager.save(version);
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