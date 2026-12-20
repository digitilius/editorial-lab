// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.entity.ModelConnection;
import com.digitilius.editoriallab.llm.ByokKeyFailedEventProperties;
import com.digitilius.editoriallab.llm.ResolvedConnection;
import io.jmix.core.DataManager;
import io.jmix.core.FluentLoader;
import io.jmix.core.security.SystemAuthenticator;
import online.digitilius.llmconnection.entity.LlmConnectionPurpose;
import online.digitilius.llmconnection.runtime.LlmConnectionSnapshot;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@org.mockito.junit.jupiter.MockitoSettings(strictness = org.mockito.quality.Strictness.LENIENT)
@SuppressWarnings("unchecked")
class ByokKeyFailedNotifierTest {

    @Mock
    EventLog eventLog;

    @Mock
    SystemAuthenticator systemAuthenticator;

    @Mock
    DataManager dataManager;

    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-01-01T00:00:00Z"));
    private final ByokKeyFailedEventProperties properties = new ByokKeyFailedEventProperties();

    private ByokKeyFailedNotifier notifier;

    @BeforeEach
    void setUp() {
        properties.setDedupeWindow(Duration.ofMinutes(10));
        Clock clock = Clock.fixed(now.get(), ZoneOffset.UTC);
        notifier = new ByokKeyFailedNotifier(eventLog, systemAuthenticator, dataManager, clock, properties);
        doAnswer(invocation -> {
            invocation.getArgument(0, Runnable.class).run();
            return null;
        }).when(systemAuthenticator).runWithSystem(any(Runnable.class));
    }

    @Test
    void skipsWhenNotOwnKey() {
        UUID officeId = UUID.randomUUID();
        notifier.onByokAuthFailure(officeId, resolved(officeId, false));
        verify(eventLog, never()).append(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void appendsEventWithSafePayload() {
        UUID officeId = UUID.randomUUID();
        ResolvedConnection resolved = resolved(officeId, true);
        stubOffice(officeId);

        notifier.onByokAuthFailure(officeId, resolved);

        ArgumentCaptor<Map<String, Object>> payloadCaptor = ArgumentCaptor.forClass(Map.class);
        verify(eventLog).append(
                eq(EventType.BYOK_KEY_FAILED),
                any(EditorialOffice.class),
                isNull(),
                isNull(),
                eq(ByokKeyFailedNotifier.TARGET_TYPE_MODEL_CONNECTION),
                eq(resolved.modelConnection().getId()),
                payloadCaptor.capture());
        Map<String, Object> payload = payloadCaptor.getValue();
        assertThat(payload).containsKey("modelConnectionId").containsKey("provider");
        assertThat(payload.values()).noneMatch(value -> value.toString().contains("sk-test"));
    }

    @Test
    void dedupesWithinWindowThenAllowsAfterWindow() {
        UUID officeId = UUID.randomUUID();
        ResolvedConnection resolved = resolved(officeId, true);
        stubOffice(officeId);

        notifier.onByokAuthFailure(officeId, resolved);
        notifier.onByokAuthFailure(officeId, resolved);
        verify(eventLog, times(1)).append(any(), any(), any(), any(), any(), any(), any());

        now.set(now.get().plus(Duration.ofMinutes(11)));
        notifier = new ByokKeyFailedNotifier(
                eventLog,
                systemAuthenticator,
                dataManager,
                Clock.fixed(now.get(), ZoneOffset.UTC),
                properties);
        notifier.onByokAuthFailure(officeId, resolved);
        verify(eventLog, times(2)).append(any(), any(), any(), any(), any(), any(), any());
    }

    private void stubOffice(UUID officeId) {
        EditorialOffice office = mock(EditorialOffice.class);
        when(office.getId()).thenReturn(officeId);
        FluentLoader<EditorialOffice> loader = mock(FluentLoader.class);
        FluentLoader.ById<EditorialOffice> byId = mock(FluentLoader.ById.class);
        when(dataManager.load(EditorialOffice.class)).thenReturn(loader);
        when(loader.id(officeId)).thenReturn(byId);
        when(byId.optional()).thenReturn(Optional.of(office));
    }

    private static ResolvedConnection resolved(UUID officeId, boolean ownKey) {
        ModelConnection connection = new ModelConnection();
        connection.setId(UUID.randomUUID());
        LlmConnectionSnapshot snapshot = new LlmConnectionSnapshot(
                UUID.randomUUID(),
                "code-" + officeId,
                "openai",
                LlmConnectionPurpose.CHAT,
                "https://example.test",
                "sk-test-secret",
                "model",
                null,
                null,
                null,
                null,
                false);
        return new ResolvedConnection(connection, snapshot, ownKey);
    }
}