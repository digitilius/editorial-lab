// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

import com.digitilius.editoriallab.process.DigestCycleProcess;
import com.digitilius.editoriallab.process.EngineClient;
import com.digitilius.editoriallab.process.EngineConflictException;
import com.digitilius.editoriallab.process.EngineExternalJob;
import com.digitilius.editoriallab.process.EngineProperties;
import com.digitilius.editoriallab.process.EngineUnavailableException;
import io.jmix.core.security.SystemAuthenticator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ExternalJobRunnerTest {

    private static final String TOPIC = "checks.enqueue";
    private static final String WORKER_ID = "test-worker";
    private static final UUID ARTICLE_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final String TENANT = "22222222-2222-2222-2222-222222222222";

    @Mock
    EngineClient engineClient;

    @Mock
    SystemAuthenticator systemAuthenticator;

    @Mock
    ExternalJobHandler handler;

    EngineProperties engineProperties;
    EngineWorkerProperties workerProperties;
    ExternalJobRunner runner;

    @BeforeEach
    void setUp() {
        engineProperties = new EngineProperties();
        engineProperties.setEnabled(true);
        workerProperties = new EngineWorkerProperties();
        workerProperties.setEnabled(true);
        workerProperties.setWorkerId(WORKER_ID);
        workerProperties.setRetryTimeout(Duration.ofMinutes(1));
        workerProperties.setDefaultRetries(3);
        workerProperties.setLockDuration(Duration.ofMinutes(5));
        workerProperties.setBatchSize(5);

        when(handler.topic()).thenReturn(TOPIC);
        when(systemAuthenticator.withSystem(any())).thenAnswer(inv -> ((SystemAuthenticator.AuthenticatedOperation<?>) inv.getArgument(0)).call());

        runner = newRunner(handler);
    }

    @Test
    void successCompletesWithVariables() throws Exception {
        EngineExternalJob job = jobWithTenant(TENANT, 3, ARTICLE_ID);
        when(engineClient.acquire(eq(TOPIC), any(), anyInt(), eq(WORKER_ID))).thenReturn(List.of(job));
        when(handler.handle(any())).thenReturn(new ExternalJobResult(Map.of("status", "ok")));

        runner.pollOnce();

        verify(engineClient).complete(job.id(), WORKER_ID, Map.of("status", "ok"));
        verify(engineClient, never()).fail(anyString(), anyString(), anyString(), anyInt(), any());
    }

    @Test
    void handlerExceptionFailsWithDecrementedRetries() throws Exception {
        EngineExternalJob job = jobWithTenant(TENANT, 3, ARTICLE_ID);
        when(engineClient.acquire(eq(TOPIC), any(), anyInt(), eq(WORKER_ID))).thenReturn(List.of(job));
        when(handler.handle(any())).thenThrow(new RuntimeException("boom"));

        runner.pollOnce();

        verify(engineClient, never()).complete(anyString(), anyString(), any());
        verify(engineClient).fail(job.id(), WORKER_ID, "boom", 2, workerProperties.getRetryTimeout());
    }

    @Test
    void permanentFailureUsesZeroRetries() throws Exception {
        EngineExternalJob job = jobWithTenant(TENANT, 3, ARTICLE_ID);
        when(engineClient.acquire(eq(TOPIC), any(), anyInt(), eq(WORKER_ID))).thenReturn(List.of(job));
        when(handler.handle(any())).thenThrow(new ExternalJobPermanentFailureException("no retry"));

        runner.pollOnce();

        verify(engineClient).fail(job.id(), WORKER_ID, "no retry", 0, null);
        verify(engineClient, never()).complete(anyString(), anyString(), any());
    }

    @Test
    void completeConflictSwallowed() throws Exception {
        EngineExternalJob job = jobWithTenant(TENANT, 3, ARTICLE_ID);
        when(engineClient.acquire(eq(TOPIC), any(), anyInt(), eq(WORKER_ID))).thenReturn(List.of(job));
        when(handler.handle(any())).thenReturn(ExternalJobResult.EMPTY);
        doThrow(new EngineConflictException("conflict", null))
                .when(engineClient)
                .complete(job.id(), WORKER_ID, Map.of());

        assertThatCode(() -> runner.pollOnce()).doesNotThrowAnyException();
        verify(handler, never()).afterComplete(any());
    }

    @Test
    void engineUnavailableOnAcquireSkipsCycle() {
        ExternalJobHandler second = mock(ExternalJobHandler.class);
        when(second.topic()).thenReturn("checks.expire");
        runner = newRunner(handler, second);

        when(engineClient.acquire(eq(TOPIC), any(), anyInt(), eq(WORKER_ID)))
                .thenThrow(new EngineUnavailableException("down", null));

        runner.pollOnce();

        verify(engineClient).acquire(eq(TOPIC), any(), anyInt(), eq(WORKER_ID));
        verify(engineClient, never()).acquire(eq("checks.expire"), any(), anyInt(), anyString());
    }

    @Test
    void missingTenantIdFailsWithoutHandler() throws Exception {
        EngineExternalJob job = new EngineExternalJob(
                "j-missing",
                "el-1",
                "pi-1",
                null,
                null,
                3,
                variables(ARTICLE_ID));
        when(engineClient.acquire(eq(TOPIC), any(), anyInt(), eq(WORKER_ID))).thenReturn(List.of(job));

        runner.pollOnce();

        verify(engineClient).fail(
                "j-missing",
                WORKER_ID,
                ExternalJobRunner.MISSING_TENANT_MESSAGE,
                0,
                null);
        verify(handler, never()).handle(any());
    }

    @Test
    void noHandlersNeverAcquires() {
        runner = new ExternalJobRunner(
                engineProperties,
                workerProperties,
                engineClient,
                new ExternalJobHandlerRegistry(List.of()),
                systemAuthenticator);

        runner.pollOnce();

        verify(engineClient, never()).acquire(anyString(), any(), anyInt(), anyString());
    }

    @Test
    void systemAuthenticatorWrapsHandle() throws Exception {
        EngineExternalJob job = jobWithTenant(TENANT, 3, ARTICLE_ID);
        when(engineClient.acquire(eq(TOPIC), any(), anyInt(), eq(WORKER_ID))).thenReturn(List.of(job));
        when(handler.handle(any())).thenThrow(new RuntimeException("wrapped"));

        runner.pollOnce();

        verify(systemAuthenticator).withSystem(any());
    }

    @Test
    void nullRetriesUsesDefaultRetries() throws Exception {
        EngineExternalJob job = new EngineExternalJob(
                "j-null-retries",
                "el-1",
                "pi-1",
                "ex-1",
                TENANT,
                null,
                variables(ARTICLE_ID));
        when(engineClient.acquire(eq(TOPIC), any(), anyInt(), eq(WORKER_ID))).thenReturn(List.of(job));
        when(handler.handle(any())).thenThrow(new RuntimeException("retry me"));

        runner.pollOnce();

        verify(engineClient).fail("j-null-retries", WORKER_ID, "retry me", 2, workerProperties.getRetryTimeout());
    }

    @Test
    void duplicateTopicFailsAtRegistryConstruction() {
        ExternalJobHandler other = mock(ExternalJobHandler.class);
        when(other.topic()).thenReturn(TOPIC);

        assertThatThrownBy(() -> new ExternalJobHandlerRegistry(List.of(handler, other)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Duplicate external job handler topic");
    }

    @Test
    void afterCompleteCalledOnceAfterSuccessfulComplete() throws Exception {
        EngineExternalJob job = jobWithTenant(TENANT, 3, ARTICLE_ID);
        when(engineClient.acquire(eq(TOPIC), any(), anyInt(), eq(WORKER_ID))).thenReturn(List.of(job));
        when(handler.handle(any())).thenReturn(ExternalJobResult.EMPTY);

        runner.pollOnce();

        InOrder order = inOrder(engineClient, handler);
        order.verify(engineClient).complete(job.id(), WORKER_ID, Map.of());
        order.verify(handler).afterComplete(any());
    }

    @Test
    void afterCompleteNotCalledOnHandlerFailure() throws Exception {
        EngineExternalJob job = jobWithTenant(TENANT, 3, ARTICLE_ID);
        when(engineClient.acquire(eq(TOPIC), any(), anyInt(), eq(WORKER_ID))).thenReturn(List.of(job));
        when(handler.handle(any())).thenThrow(new RuntimeException("fail"));

        runner.pollOnce();

        verify(handler, never()).afterComplete(any());
    }

    @Test
    void afterCompleteNotCalledWhenCompleteThrowsConflict() throws Exception {
        EngineExternalJob job = jobWithTenant(TENANT, 3, ARTICLE_ID);
        when(engineClient.acquire(eq(TOPIC), any(), anyInt(), eq(WORKER_ID))).thenReturn(List.of(job));
        when(handler.handle(any())).thenReturn(ExternalJobResult.EMPTY);
        doThrow(new EngineConflictException("lost lock", null))
                .when(engineClient)
                .complete(job.id(), WORKER_ID, Map.of());

        runner.pollOnce();

        verify(handler, never()).afterComplete(any());
    }

    @Test
    void afterCompleteExceptionDoesNotEscapePollOnce() throws Exception {
        EngineExternalJob job = jobWithTenant(TENANT, 3, ARTICLE_ID);
        when(engineClient.acquire(eq(TOPIC), any(), anyInt(), eq(WORKER_ID))).thenReturn(List.of(job));
        when(handler.handle(any())).thenReturn(ExternalJobResult.EMPTY);
        doThrow(new RuntimeException("hook failed")).when(handler).afterComplete(any());

        assertThatCode(() -> runner.pollOnce()).doesNotThrowAnyException();
    }

    @Test
    void failEngineExceptionIsSwallowed() throws Exception {
        EngineExternalJob job = jobWithTenant(TENANT, 3, ARTICLE_ID);
        when(engineClient.acquire(eq(TOPIC), any(), anyInt(), eq(WORKER_ID))).thenReturn(List.of(job));
        when(handler.handle(any())).thenThrow(new RuntimeException("fail"));
        doThrow(new EngineConflictException("fail rejected", null))
                .when(engineClient)
                .fail(eq(job.id()), eq(WORKER_ID), anyString(), anyInt(), any());

        assertThatCode(() -> runner.pollOnce()).doesNotThrowAnyException();
    }

    @Test
    void digestCollectJobCompletesWithVariables() throws Exception {
        String topic = DigestCycleProcess.TOPIC_DIGEST_COLLECT;
        when(handler.topic()).thenReturn(topic);
        UUID digestId = UUID.fromString("33333333-3333-3333-3333-333333333333");
        EngineExternalJob job = new EngineExternalJob(
                "j-digest",
                DigestCycleProcess.ELEMENT_ST_COLLECT,
                "pi-digest",
                "ex-digest",
                TENANT,
                3,
                List.of(new EngineExternalJob.RestVariable(
                        DigestCycleProcess.VAR_DIGEST_ID, "string", digestId.toString())));
        when(engineClient.acquire(eq(topic), any(), anyInt(), eq(WORKER_ID))).thenReturn(List.of(job));
        when(handler.handle(any())).thenReturn(new ExternalJobResult(Map.of("agentId", "agent-uuid")));
        ExternalJobRunner digestRunner = newRunner(handler);

        digestRunner.pollOnce();

        verify(engineClient).complete(job.id(), WORKER_ID, Map.of("agentId", "agent-uuid"));
    }

    @Test
    void contextAccessorIllegalStateExceptionIsRetryableFail() throws Exception {
        EngineExternalJob job = new EngineExternalJob(
                "j-no-article",
                "el-1",
                "pi-1",
                "ex-1",
                TENANT,
                2,
                List.of());
        when(engineClient.acquire(eq(TOPIC), any(), anyInt(), eq(WORKER_ID))).thenReturn(List.of(job));
        when(handler.handle(any())).thenAnswer(inv -> {
            ExternalJobContext ctx = inv.getArgument(0);
            ctx.articleId();
            return ExternalJobResult.EMPTY;
        });

        runner.pollOnce();

        verify(engineClient).fail(eq("j-no-article"), eq(WORKER_ID), anyString(), eq(1), eq(workerProperties.getRetryTimeout()));
    }

    private ExternalJobRunner newRunner(ExternalJobHandler... handlers) {
        return new ExternalJobRunner(
                engineProperties,
                workerProperties,
                engineClient,
                new ExternalJobHandlerRegistry(List.of(handlers)),
                systemAuthenticator);
    }

    private static EngineExternalJob jobWithTenant(String tenantId, Integer retries, UUID articleId) {
        return new EngineExternalJob(
                "j-1",
                "el-1",
                "pi-1",
                "ex-1",
                tenantId,
                retries,
                variables(articleId));
    }

    private static List<EngineExternalJob.RestVariable> variables(UUID articleId) {
        return List.of(new EngineExternalJob.RestVariable("articleId", "string", articleId.toString()));
    }
}