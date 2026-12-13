// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.webhook;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.EngineWebhookEvent;
import com.digitilius.editoriallab.process.TaskProjection;
import io.jmix.core.DataManager;
import io.jmix.core.TimeSource;
import io.jmix.core.security.SystemAuthenticator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.Optional;
import java.util.UUID;

/**
 * Handles a verified engine webhook. Delivery is at-least-once and unordered, so the body only says
 * which process to look at: the core reconciles the article from the engine REST API
 * ({@link TaskProjection}) and records the {@code eventId}, after which a repeat is acknowledged
 * without work. Fields read from the body: {@code eventId}, {@code eventType}, {@code taskId},
 * {@code processInstanceId}, {@code businessKey}, {@code tenantId}.
 */
@Service
public class EngineWebhookService {

    private static final Logger log = LoggerFactory.getLogger(EngineWebhookService.class);

    /** Outcome of a delivery. */
    public enum Outcome { PROCESSED, DUPLICATE, IGNORED }

    private final ObjectMapper objectMapper;
    private final TaskProjection taskProjection;
    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;
    private final TimeSource timeSource;

    public EngineWebhookService(ObjectMapper objectMapper,
                                TaskProjection taskProjection,
                                DataManager dataManager,
                                SystemAuthenticator systemAuthenticator,
                                TimeSource timeSource) {
        this.objectMapper = objectMapper;
        this.taskProjection = taskProjection;
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
        this.timeSource = timeSource;
    }

    /**
     * @throws InvalidWebhookException when the body is not usable
     * @throws com.digitilius.editoriallab.process.EngineException when the engine cannot be read; the
     *                                                             event is not recorded, so a retry works
     */
    public Outcome handle(byte[] body, @Nullable String eventIdHeader) {
        JsonNode root;
        try {
            root = objectMapper.readTree(body);
        } catch (JacksonException e) {
            throw new InvalidWebhookException("Body is not JSON");
        }
        if (root == null || !root.isObject()) {
            throw new InvalidWebhookException("Body is not a JSON object");
        }
        String eventId = text(root, "eventId");
        if (eventId == null) {
            eventId = eventIdHeader;
        } else if (eventIdHeader != null && !eventIdHeader.equals(eventId)) {
            throw new InvalidWebhookException("X-Webhook-Event-Id does not match the body");
        }
        if (eventId == null || eventId.isBlank() || eventId.length() > 64) {
            throw new InvalidWebhookException("Missing or invalid eventId");
        }
        String eventType = text(root, "eventType");
        String taskId = text(root, "taskId");
        String processInstanceId = text(root, "processInstanceId");
        String businessKey = text(root, "businessKey");
        String tenantId = text(root, "tenantId");
        log.info("Engine webhook {} {} task {} process {}", eventId, eventType, taskId, processInstanceId);

        if (alreadyProcessed(eventId)) {
            log.info("Engine webhook {} is a repeat", eventId);
            return Outcome.DUPLICATE;
        }
        Optional<UUID> articleId = findArticle(processInstanceId, businessKey, tenantId);
        Outcome outcome;
        if (articleId.isPresent()) {
            taskProjection.reconcileArticle(articleId.get());
            outcome = Outcome.PROCESSED;
        } else {
            log.warn("Engine webhook {} refers to no known article (process {}, business key {})",
                    eventId, processInstanceId, businessKey);
            outcome = Outcome.IGNORED;
        }
        record(eventId, eventType, taskId, processInstanceId, tenantId);
        return outcome;
    }

    private Optional<UUID> findArticle(@Nullable String processInstanceId,
                                       @Nullable String businessKey,
                                       @Nullable String tenantId) {
        if (processInstanceId != null) {
            Optional<UUID> byProcess = taskProjection.findArticleByProcessInstance(processInstanceId);
            if (byProcess.isPresent()) {
                return byProcess;
            }
        }
        if (businessKey == null || tenantId == null) {
            return Optional.empty();
        }
        UUID articleId;
        try {
            articleId = UUID.fromString(businessKey);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        return systemAuthenticator.withSystem(() -> dataManager.load(Article.class)
                .id(articleId)
                .fetchPlan(builder -> builder.add("office"))
                .optional()
                .filter(a -> a.getOffice().getId().toString().equals(tenantId))
                .filter(a -> a.getProcessInstanceId() != null)
                .map(Article::getId));
    }

    private boolean alreadyProcessed(String eventId) {
        return systemAuthenticator.withSystem(() -> dataManager.load(EngineWebhookEvent.class)
                .query("select e from editlab_EngineWebhookEvent e where e.eventId = :eventId")
                .parameter("eventId", eventId)
                .optional()
                .isPresent());
    }

    private void record(String eventId,
                        @Nullable String eventType,
                        @Nullable String taskId,
                        @Nullable String processInstanceId,
                        @Nullable String tenantId) {
        systemAuthenticator.runWithSystem(() -> {
            EngineWebhookEvent event = dataManager.create(EngineWebhookEvent.class);
            event.setEventId(eventId);
            event.setEventType(truncate(eventType, 50));
            event.setTaskId(truncate(taskId, 64));
            event.setProcessInstanceId(truncate(processInstanceId, 64));
            event.setTenantId(truncate(tenantId, 64));
            event.setReceivedAt(timeSource.now().toOffsetDateTime());
            try {
                dataManager.save(event);
            } catch (RuntimeException e) {
                // A concurrent delivery of the same event recorded it first; the reconciliation is idempotent.
                if (!alreadyProcessed(eventId)) {
                    throw e;
                }
            }
        });
    }

    @Nullable
    private static String text(JsonNode root, String field) {
        JsonNode node = root.get(field);
        return node == null || node.isNull() || !node.isValueNode() ? null : node.asString();
    }

    @Nullable
    private static String truncate(@Nullable String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
