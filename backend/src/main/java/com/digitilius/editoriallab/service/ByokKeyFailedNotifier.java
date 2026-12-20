// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.entity.ModelConnection;
import com.digitilius.editoriallab.llm.ByokKeyFailedEventProperties;
import com.digitilius.editoriallab.llm.ResolvedConnection;
import io.jmix.core.DataManager;
import io.jmix.core.security.SystemAuthenticator;
import online.digitilius.llmconnection.runtime.LlmConnectionSnapshot;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component("editlab_ByokKeyFailedNotifier")
public class ByokKeyFailedNotifier {

    static final String TARGET_TYPE_MODEL_CONNECTION = "ModelConnection";

    private static final Logger LOG = LoggerFactory.getLogger(ByokKeyFailedNotifier.class);

    private final EventLog eventLog;
    private final SystemAuthenticator systemAuthenticator;
    private final DataManager dataManager;
    private final Clock clock;
    private final ByokKeyFailedEventProperties properties;
    private final ConcurrentHashMap<UUID, Instant> lastNotifiedAt = new ConcurrentHashMap<>();

    public ByokKeyFailedNotifier(
            EventLog eventLog,
            SystemAuthenticator systemAuthenticator,
            DataManager dataManager,
            Clock clock,
            ByokKeyFailedEventProperties properties) {
        this.eventLog = eventLog;
        this.systemAuthenticator = systemAuthenticator;
        this.dataManager = dataManager;
        this.clock = clock;
        this.properties = properties;
    }

    /**
     * Appends an office {@link EventType#BYOK_KEY_FAILED} record and SSE when BYOK credentials are rejected.
     * Never throws; deduplicates per {@link ModelConnection} within {@link ByokKeyFailedEventProperties#getDedupeWindow()}.
     */
    public void onByokAuthFailure(UUID officeId, ResolvedConnection resolved) {
        try {
            if (officeId == null || resolved == null || !resolved.ownKey()) {
                return;
            }
            ModelConnection modelConnection = resolved.modelConnection();
            if (modelConnection == null || modelConnection.getId() == null) {
                return;
            }
            UUID connectionId = modelConnection.getId();
            Instant now = clock.instant();
            Duration window = properties.getDedupeWindow();
            Instant previous = lastNotifiedAt.get(connectionId);
            if (previous != null && Duration.between(previous, now).compareTo(window) < 0) {
                return;
            }

            LlmConnectionSnapshot snapshot = resolved.snapshot();
            String provider = snapshot != null && snapshot.provider() != null && !snapshot.provider().isBlank()
                    ? snapshot.provider()
                    : "unknown";
            Map<String, Object> payload = Map.of(
                    "modelConnectionId", connectionId.toString(),
                    "provider", provider);

            systemAuthenticator.runWithSystem(() -> {
                EditorialOffice office = dataManager.load(EditorialOffice.class).id(officeId).optional().orElse(null);
                if (office == null) {
                    return;
                }
                eventLog.append(
                        EventType.BYOK_KEY_FAILED,
                        office,
                        null,
                        null,
                        TARGET_TYPE_MODEL_CONNECTION,
                        connectionId,
                        payload);
                lastNotifiedAt.put(connectionId, now);
            });
        } catch (RuntimeException failure) {
            UUID connectionId = resolved != null && resolved.modelConnection() != null
                    ? resolved.modelConnection().getId()
                    : null;
            LOG.warn(
                    "event=byokKeyFailedNotifyFailed officeId={} modelConnectionId={}",
                    officeId,
                    connectionId);
        }
    }
}