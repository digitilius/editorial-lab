// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.digitilius.editoriallab.entity.ModelConnection;
import com.digitilius.editoriallab.service.ByokKeyFailedNotifier;
import com.digitilius.editoriallab.entity.Prompt;
import com.digitilius.editoriallab.entity.PromptVersion;
import com.digitilius.editoriallab.entity.Purpose;
import online.digitilius.llmconnection.LlmConnectionException;
import online.digitilius.llmconnection.entity.LlmConnectionPurpose;
import online.digitilius.llmconnection.runtime.LlmConnectionSnapshot;
import online.digitilius.llmconnection.runtime.LlmStreamChunk;
import online.digitilius.llmconnection.runtime.LlmUsage;
import reactor.core.publisher.Flux;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DefaultLlmGatewayTest {

    private static final String OBJECT_SCHEMA =
            """
            {"type":"object","properties":{"ok":{"type":"boolean"}},"required":["ok"],"additionalProperties":false}
            """;

    @Mock
    PromptRegistry promptRegistry;

    @Mock
    ConnectionResolver connectionResolver;

    @Mock
    QuotaHook quotaHook;

    @Mock
    UsageRecordWriter usageRecordWriter;

    @Mock
    ByokKeyFailedNotifier byokKeyFailedNotifier;

    private final RecordingSleeper sleeper = new RecordingSleeper();
    private final ScriptedModelInvoker modelInvoker = new ScriptedModelInvoker();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private ListAppender<ILoggingEvent> logAppender;

    private DefaultLlmGateway gateway;
    private LlmStreamProperties streamProperties;
    private EditorialHarness harness;

    @BeforeEach
    void setUp() throws Exception {
        LlmRetryProperties retryProperties = new LlmRetryProperties();
        streamProperties = new LlmStreamProperties();
        streamProperties.setTimeout(Duration.ofMinutes(10));
        Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
        gateway = newGateway(clock, streamProperties);
        harness = new EditorialHarness();
        when(quotaHook.canSpend(any(), any(), anyBoolean())).thenReturn(QuotaDecision.ALLOW);
        when(connectionResolver.resolve(any(), any(), any())).thenReturn(harness.resolved());
        when(promptRegistry.approved(eq("check.test"), eq(harness.officeId)))
                .thenAnswer(invocation -> harness.promptVersion());

        Logger logger = (Logger) LoggerFactory.getLogger(LlmAttemptLogger.class);
        logAppender = new ListAppender<>();
        logAppender.start();
        logger.addAppender(logAppender);
    }

    @AfterEach
    void tearDown() {
        Logger logger = (Logger) LoggerFactory.getLogger(LlmAttemptLogger.class);
        logger.detachAppender(logAppender);
    }

    @Test
    void plainStringCallWritesOneUsageRecord() throws Exception {
        modelInvoker.thenReturn("hello", 3, 5);
        LlmResult<String> result = gateway.call(harness.context(), harness.stringRequest("Say {{x}}", Map.of("x", "hi")));
        assertThat(result.value()).isEqualTo("hello");
        assertThat(result.inputTokens()).isEqualTo(3);
        assertThat(result.outputTokens()).isEqualTo(5);
        verify(usageRecordWriter, times(1)).write(any(), any(), any(), eq(1), any(), eq(true), isNull(), any(), anyBoolean(),
                any(), any(), eq("hello"), any());
        assertThat(modelInvoker.remaining()).isZero();
    }

    @Test
    void schemaSuccessParsesFencedJson() throws Exception {
        modelInvoker.thenReturn("```json\n{\"ok\":true}\n```", 10, 2);
        LlmResult<Map> result = gateway.call(harness.context(), harness.mapRequest());
        assertThat(result.value()).containsEntry("ok", true);
        verify(usageRecordWriter, times(1)).write(any(), any(), any(), eq(1), any(), eq(true), isNull(), any(), anyBoolean(),
                any(), any(), any(), any());
    }

    @Test
    void repairSuccessWritesTwoRecords() throws Exception {
        modelInvoker.thenReturn("not-json", 1, 1);
        modelInvoker.thenReturn("{\"ok\":true}", 2, 3);
        LlmResult<Map> result = gateway.call(harness.context(), harness.mapRequest());
        assertThat(result.value()).containsEntry("ok", true);
        assertThat(result.inputTokens()).isEqualTo(2);
        assertThat(result.outputTokens()).isEqualTo(3);
        ArgumentCaptor<Integer> attempts = ArgumentCaptor.forClass(Integer.class);
        verify(usageRecordWriter, times(2))
                .write(any(), any(), any(), attempts.capture(), any(), anyBoolean(), any(), any(), anyBoolean(),
                        any(), any(), any(), any());
        assertThat(attempts.getAllValues()).containsExactly(1, 2);
    }

    @Test
    void repairStillInvalidThrowsInvalidOutput() {
        modelInvoker.thenReturn("{}", 1, 1);
        modelInvoker.thenReturn("{\"unexpected\":true}", 1, 1);
        assertThatThrownBy(() -> gateway.call(harness.context(), harness.mapRequest()))
                .isInstanceOf(InvalidOutputException.class);
        verify(usageRecordWriter, times(2)).write(any(), any(), any(), anyInt(), any(), anyBoolean(), any(), any(),
                anyBoolean(), any(), any(), any(), any());
    }

    @Test
    void transientThenSuccessRetriesOnce() throws Exception {
        modelInvoker.thenFail(transientHttp(503, "down"));
        modelInvoker.thenReturn("ok", 4, 1);
        LlmResult<String> result = gateway.call(harness.context(), harness.stringRequest("text", Map.of()));
        assertThat(result.value()).isEqualTo("ok");
        verify(usageRecordWriter, times(2)).write(any(), any(), any(), anyInt(), any(), anyBoolean(), any(), any(),
                anyBoolean(), any(), any(), any(), any());
        assertThat(sleeper.sleeps()).containsExactly(Duration.ofSeconds(2));
    }

    @Test
    void transientExhaustionAfterThreeAttempts() {
        modelInvoker.thenFail(transientHttp(503, "a"));
        modelInvoker.thenFail(transientHttp(503, "b"));
        modelInvoker.thenFail(transientHttp(503, "c"));
        assertThatThrownBy(() -> gateway.call(harness.context(), harness.stringRequest("t", Map.of())))
                .isInstanceOf(TransientLlmException.class)
                .satisfies(ex -> assertThat(((TransientLlmException) ex).getCode())
                        .isEqualTo(DefaultLlmGateway.TRANSIENT_EXHAUSTED));
        verify(usageRecordWriter, times(3)).write(any(), any(), any(), anyInt(), any(), eq(false), any(), any(),
                eq(false), any(), any(), isNull(), any());
        assertThat(sleeper.sleeps()).containsExactly(Duration.ofSeconds(2), Duration.ofSeconds(8));
    }

    @Test
    void honorsRetryAfterHeader() throws Exception {
        modelInvoker.thenFail(transientHttp(429, "slow", "120"));
        modelInvoker.thenReturn("done", 1, 1);
        gateway.call(harness.context(), harness.stringRequest("t", Map.of()));
        assertThat(sleeper.sleeps()).containsExactly(Duration.ofSeconds(30));
    }

    @Test
    void byok401FailsOnceWithoutRetry() throws Exception {
        modelInvoker.thenFail(new LlmConnectionException("chatFailed", "x", response(401, "nope", new HttpHeaders())));
        when(connectionResolver.resolve(any(), any(), any())).thenReturn(harness.resolvedOwnKey());
        assertThatThrownBy(() -> gateway.call(harness.context(), harness.stringRequest("t", Map.of())))
                .isInstanceOf(ByokKeyFailedException.class);
        verify(byokKeyFailedNotifier).onByokAuthFailure(eq(harness.officeId), any());
        verify(usageRecordWriter, times(1)).write(any(), any(), any(), eq(1), isNull(), eq(false), any(), any(),
                eq(false), any(), any(), isNull(), any());
        assertThat(modelInvoker.remaining()).isZero();
    }

    @Test
    void platform401UsesPlatformKeyFailed() {
        modelInvoker.thenFail(new LlmConnectionException("chatFailed", "x", response(401, "nope", new HttpHeaders())));
        assertThatThrownBy(() -> gateway.call(harness.context(), harness.stringRequest("t", Map.of())))
                .isInstanceOf(LlmException.class)
                .satisfies(ex -> assertThat(((LlmException) ex).getCode())
                        .isEqualTo(LlmErrorClassifier.PLATFORM_KEY_FAILED));
        verify(byokKeyFailedNotifier, never()).onByokAuthFailure(any(), any());
    }

    @Test
    void contextTooLongWritesOneRecord() {
        modelInvoker.thenFail(response(400, "maximum context length exceeded", new HttpHeaders()));
        assertThatThrownBy(() -> gateway.call(harness.context(), harness.stringRequest("t", Map.of())))
                .isInstanceOf(ContextTooLongException.class);
        verify(usageRecordWriter, times(1)).write(any(), any(), any(), eq(1), isNull(), eq(false), any(), any(),
                eq(false), any(), any(), isNull(), any());
    }

    @Test
    void quotaDenySkipsInvokerAndWriter() {
        when(quotaHook.canSpend(any(), any(), anyBoolean())).thenReturn(QuotaDecision.DENY);
        assertThatThrownBy(() -> gateway.call(harness.context(), harness.stringRequest("t", Map.of())))
                .isInstanceOf(LlmException.class)
                .satisfies(ex -> assertThat(((LlmException) ex).getCode()).isEqualTo(DefaultLlmGateway.QUOTA_DENIED));
        verify(usageRecordWriter, never()).write(any(), any(), any(), anyInt(), any(), anyBoolean(), any(), any(),
                anyBoolean(), any(), any(), any(), any());
        assertThat(modelInvoker.remaining()).isEqualTo(0);
    }

    @Test
    void missingPromptVariableFailsPreflight() {
        assertThatThrownBy(() -> gateway.call(
                        harness.context(),
                        harness.stringRequest("Hello {{missing}}", Map.of("x", "1"))))
                .isInstanceOf(LlmException.class)
                .satisfies(ex -> assertThat(((LlmException) ex).getCode())
                        .isEqualTo(PromptTemplateRenderer.PROMPT_VAR_MISSING));
        verify(usageRecordWriter, never()).write(any(), any(), any(), anyInt(), any(), anyBoolean(), any(), any(),
                anyBoolean(), any(), any(), any(), any());
    }

    @Test
    void outputSchemaRequiredForStructuredType() {
        LlmRequest<Map> req = new LlmRequest<>(
                "check.test", Map.of(), List.of(), Map.class, null, null, null);
        assertThatThrownBy(() -> gateway.call(harness.context(), req))
                .isInstanceOf(LlmException.class)
                .satisfies(ex -> assertThat(((LlmException) ex).getCode())
                        .isEqualTo(DefaultLlmGateway.OUTPUT_SCHEMA_REQUIRED));
    }

    @Test
    void writerFailureDoesNotFailCall() throws Exception {
        doThrow(new RuntimeException("db down"))
                .when(usageRecordWriter)
                .write(any(), any(), any(), anyInt(), any(), anyBoolean(), any(), any(), anyBoolean(), any(), any(),
                        any(), any());
        modelInvoker.thenReturn("ok", 1, 1);
        LlmResult<String> result = gateway.call(harness.context(), harness.stringRequest("plain", Map.of()));
        assertThat(result.value()).isEqualTo("ok");
    }

    @Test
    void logsDoNotContainPromptSecrets() throws Exception {
        String secret = "SECRET_VAR_VALUE_XYZ";
        modelInvoker.thenReturn("safe-output", 1, 1);
        gateway.call(harness.context(), harness.stringRequest("Value={{v}}", Map.of("v", secret)));
        String joined = logAppender.list.stream().map(ILoggingEvent::getFormattedMessage).reduce("", String::concat);
        assertThat(joined).doesNotContain(secret);
    }

    @Test
    void streamCompletesWithUsageOnLastChunk() throws Exception {
        modelInvoker.thenStreamChunks(
                new LlmStreamChunk("hel", null, null),
                new LlmStreamChunk("lo", null, null),
                new LlmStreamChunk("", new LlmUsage(3, 5, null), "gpt-stream"));
        LlmStream stream = gateway.stream(harness.context(), harness.stringRequest("plain", Map.of()));
        LlmResult<String> result = stream.completion().block(Duration.ofSeconds(2));
        assertThat(result).isNotNull();
        assertThat(result.value()).isEqualTo("hello");
        assertThat(result.inputTokens()).isEqualTo(3);
        assertThat(result.outputTokens()).isEqualTo(5);
        assertThat(stream.interrupted()).isFalse();
        assertThat(stream.tokens().collectList().block(Duration.ofSeconds(2))).containsExactly("hel", "lo");
        verify(usageRecordWriter, times(1))
                .write(any(), any(), any(), eq(1), any(), eq(true), isNull(), any(), eq(false), any(), any(), eq("hello"), any());
        assertThat(modelInvoker.remaining()).isZero();
    }

    @Test
    void streamLateTokenSubscriberGetsReplay() throws Exception {
        modelInvoker.thenStreamChunks(
                new LlmStreamChunk("a", null, null), new LlmStreamChunk("b", null, null));
        LlmStream stream = gateway.stream(harness.context(), harness.stringRequest("plain", Map.of()));
        assertThat(stream.completion().block(Duration.ofSeconds(2)).value()).isEqualTo("ab");
        assertThat(stream.tokens().collectList().block(Duration.ofSeconds(2))).containsExactly("a", "b");
    }

    @Test
    void streamWithoutUsageEstimatesTokens() throws Exception {
        modelInvoker.thenStreamChunks(new LlmStreamChunk("12345678", null, null));
        LlmStream stream = gateway.stream(harness.context(), harness.stringRequest("tmpl", Map.of()));
        stream.completion().block(Duration.ofSeconds(2));
        verify(usageRecordWriter, times(1))
                .write(any(), any(), any(), eq(1), isNull(), eq(true), isNull(), any(), eq(true), any(), any(), eq("12345678"), any());
    }

    @Test
    void streamCancelAfterPartialText() throws Exception {
        modelInvoker.thenStream(Flux.concat(
                Flux.just(new LlmStreamChunk("part", null, null)), Flux.never()));
        LlmStream stream = gateway.stream(harness.context(), harness.stringRequest("plain", Map.of()));
        assertThat(stream.tokens().next().block(Duration.ofSeconds(2))).isEqualTo("part");
        stream.cancel();
        stream.cancel();
        LlmResult<String> result = stream.completion().block(Duration.ofSeconds(2));
        assertThat(result.value()).isEqualTo("part");
        assertThat(stream.interrupted()).isTrue();
        verify(usageRecordWriter, times(1)).write(any(), any(), any(), eq(1), isNull(), eq(true), isNull(), any(),
                eq(true), any(), any(), eq("part"), any());
        assertThat(modelInvoker.streamSubscriptionDisposed()).isTrue();
    }

    @Test
    void streamMidStreamTransientFailsWithPartialAccounting() throws Exception {
        modelInvoker.thenStream(Flux.concat(
                Flux.just(new LlmStreamChunk("x", null, null)),
                Flux.error(transientHttp(503, "down"))));
        LlmStream stream = gateway.stream(harness.context(), harness.stringRequest("plain", Map.of()));
        assertThatThrownBy(() -> stream.completion().block(Duration.ofSeconds(2)))
                .satisfies(ex -> assertThat(reactor.core.Exceptions.unwrap(ex)).isInstanceOf(TransientLlmException.class))
                .satisfies(ex -> assertThat(((TransientLlmException) reactor.core.Exceptions.unwrap(ex)).getCode())
                        .isEqualTo("transientFailure"));
        assertThatThrownBy(() -> stream.tokens().collectList().block(Duration.ofSeconds(2)))
                .satisfies(ex -> assertThat(reactor.core.Exceptions.unwrap(ex)).isInstanceOf(TransientLlmException.class));
        verify(usageRecordWriter, times(1))
                .write(any(), any(), any(), eq(1), isNull(), eq(true), eq("transientFailure"), any(), eq(true), any(),
                        any(), eq("x"), any());
    }

    @Test
    void streamByok401AtStart() throws Exception {
        modelInvoker.thenStreamFail(new LlmConnectionException(
                "chatFailed", "x", response(401, "nope", new HttpHeaders())));
        when(connectionResolver.resolve(any(), any(), any())).thenReturn(harness.resolvedOwnKey());
        assertThatThrownBy(() -> gateway.stream(harness.context(), harness.stringRequest("t", Map.of()))
                        .completion()
                        .block(Duration.ofSeconds(2)))
                .satisfies(ex -> assertThat(reactor.core.Exceptions.unwrap(ex)).isInstanceOf(ByokKeyFailedException.class));
        verify(byokKeyFailedNotifier).onByokAuthFailure(eq(harness.officeId), any());
        verify(usageRecordWriter, times(1))
                .write(any(), any(), any(), eq(1), isNull(), eq(false), any(), any(), eq(false), any(), any(), isNull(), any());
        assertThat(modelInvoker.remaining()).isZero();
    }

    @Test
    void streamWriterFailureStillCompletes() throws Exception {
        doThrow(new RuntimeException("db down"))
                .when(usageRecordWriter)
                .write(any(), any(), any(), anyInt(), any(), anyBoolean(), any(), any(), anyBoolean(), any(), any(),
                        any(), any());
        modelInvoker.thenStreamChunks(new LlmStreamChunk("ok", null, null));
        LlmResult<String> result = gateway.stream(harness.context(), harness.stringRequest("plain", Map.of()))
                .completion()
                .block(Duration.ofSeconds(2));
        assertThat(result.value()).isEqualTo("ok");
    }

    @Test
    void streamTimeoutIsTransientFailure() throws Exception {
        LlmStreamProperties shortTimeout = new LlmStreamProperties();
        shortTimeout.setTimeout(Duration.ofMillis(30));
        Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
        DefaultLlmGateway shortGateway = newGateway(clock, shortTimeout);
        modelInvoker.thenStream(Flux.never());
        LlmStream stream = shortGateway.stream(harness.context(), harness.stringRequest("plain", Map.of()));
        assertThatThrownBy(() -> stream.completion().block(Duration.ofSeconds(2)))
                .satisfies(ex -> assertThat(reactor.core.Exceptions.unwrap(ex)).isInstanceOf(TransientLlmException.class))
                .satisfies(ex -> assertThat(((TransientLlmException) reactor.core.Exceptions.unwrap(ex)).getCode())
                        .isEqualTo(DefaultLlmStream.STREAM_TIMEOUT));
    }

    @Test
    void streamQuotaDenySkipsInvoker() {
        when(quotaHook.canSpend(any(), any(), anyBoolean())).thenReturn(QuotaDecision.DENY);
        assertThatThrownBy(() -> gateway.stream(harness.context(), harness.stringRequest("t", Map.of())))
                .isInstanceOf(LlmException.class)
                .satisfies(ex -> assertThat(((LlmException) ex).getCode()).isEqualTo(DefaultLlmGateway.QUOTA_DENIED));
        verify(usageRecordWriter, never()).write(any(), any(), any(), anyInt(), any(), anyBoolean(), any(), any(),
                anyBoolean(), any(), any(), any(), any());
        assertThat(modelInvoker.remaining()).isZero();
    }

    @Test
    void streamUnsupportedOutputTypeFailsPreflight() {
        @SuppressWarnings({"rawtypes", "unchecked"})
        LlmRequest<String> bad = (LlmRequest) new LlmRequest<>(
                "check.test", Map.of(), List.of(), Map.class, new JsonSchema(OBJECT_SCHEMA), null, null);
        assertThatThrownBy(() -> gateway.stream(harness.context(), bad))
                .isInstanceOf(LlmException.class)
                .satisfies(ex -> assertThat(((LlmException) ex).getCode())
                        .isEqualTo(DefaultLlmGateway.STREAM_OUTPUT_UNSUPPORTED));
        assertThat(modelInvoker.remaining()).isZero();
    }

    @Test
    void streamLogsDoNotContainPromptSecrets() throws Exception {
        String secret = "STREAM_SECRET_XYZ";
        modelInvoker.thenStreamChunks(new LlmStreamChunk("out", null, null));
        gateway.stream(harness.context(), harness.stringRequest("Val={{v}}", Map.of("v", secret)))
                .completion()
                .block(Duration.ofSeconds(2));
        String joined = logAppender.list.stream().map(ILoggingEvent::getFormattedMessage).reduce("", String::concat);
        assertThat(joined).doesNotContain(secret);
        assertThat(joined).contains("stream=true");
    }

    private DefaultLlmGateway newGateway(Clock clock, LlmStreamProperties streamProps) {
        LlmRetryProperties retryProperties = new LlmRetryProperties();
        return new DefaultLlmGateway(
                promptRegistry,
                connectionResolver,
                quotaHook,
                new ModelSelector(),
                modelInvoker,
                new StructuredOutputPipeline(objectMapper),
                new LlmErrorClassifier(),
                retryProperties,
                usageRecordWriter,
                new LlmAttemptLogger(),
                sleeper,
                clock,
                streamProps,
                byokKeyFailedNotifier);
    }

    private static RestClientResponseException transientHttp(int status, String body) {
        return response(status, body, new HttpHeaders());
    }

    private static RestClientResponseException transientHttp(int status, String body, String retryAfterSeconds) {
        HttpHeaders headers = new HttpHeaders();
        headers.add("Retry-After", retryAfterSeconds);
        return response(status, body, headers);
    }

    private static RestClientResponseException response(int status, String body, HttpHeaders headers) {
        return new RestClientResponseException(
                "error",
                status,
                HttpStatus.valueOf(status).getReasonPhrase(),
                headers,
                body.getBytes(StandardCharsets.UTF_8),
                StandardCharsets.UTF_8);
    }

    private static final class EditorialHarness {

        final UUID officeId = UUID.randomUUID();
        String templateText = "template";

        CallContext context() {
            return new CallContext(officeId, null, null, null, null, Purpose.CHECK, "corr-1");
        }

        LlmRequest<String> stringRequest(String template, Map<String, Object> vars) {
            templateText = template;
            return new LlmRequest<>("check.test", vars, List.of(), String.class, null, null, null);
        }

        LlmRequest<Map> mapRequest() {
            return new LlmRequest<>(
                    "check.test",
                    Map.of(),
                    List.of(),
                    Map.class,
                    new JsonSchema(OBJECT_SCHEMA),
                    null,
                    null);
        }

        PromptVersion promptVersion() {
            PromptVersion version = new PromptVersion();
            version.setId(UUID.randomUUID());
            version.setNumber(1);
            version.setText(templateText);
            Prompt prompt = new Prompt();
            prompt.setCode("check.test");
            version.setPrompt(prompt);
            return version;
        }

        ResolvedConnection resolved() {
            return resolved(false);
        }

        ResolvedConnection resolvedOwnKey() {
            return resolved(true);
        }

        private ResolvedConnection resolved(boolean ownKey) {
            ModelConnection connection = new ModelConnection();
            connection.setId(UUID.randomUUID());
            LlmConnectionSnapshot snapshot = new LlmConnectionSnapshot(
                    UUID.randomUUID(),
                    "code",
                    "openai",
                    LlmConnectionPurpose.CHAT,
                    "https://example.test",
                    "sk-test",
                    "conn-model",
                    null,
                    null,
                    null,
                    null,
                    false);
            return new ResolvedConnection(connection, snapshot, ownKey);
        }
    }
}