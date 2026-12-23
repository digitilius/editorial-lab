// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.ModelConnection;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.security.SystemAuthenticator;
import online.digitilius.llmconnection.entity.LlmConnection;
import online.digitilius.llmconnection.runtime.LlmChatResult;
import online.digitilius.llmconnection.runtime.LlmConnectionSnapshot;
import online.digitilius.llmconnection.service.LlmConnectionResolver;
import online.digitilius.llmconnection.service.LlmConnectionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

@Service("editlab_ModelConnectionCheckService")
public class ModelConnectionCheckService {

    private static final Logger LOG = LoggerFactory.getLogger(ModelConnectionCheckService.class);

    private static final String PROBE_PROMPT = "Reply with the word ok.";
    private static final String NOT_FOUND = "Подключение не найдено";
    private static final String LLM_NOT_FOUND = "Подключение LLM не найдено";
    private static final String UNKNOWN_ERROR = "неизвестная ошибка";
    private static final int ERROR_MAX_LENGTH = 300;
    private static final int EXCERPT_MAX_LENGTH = 120;

    private static final Consumer<io.jmix.core.FetchPlanBuilder> CONNECTION_FETCH = fp -> fp
            .addFetchPlan(FetchPlan.BASE)
            .add("office", FetchPlan.BASE)
            .add("llmConnection", FetchPlan.BASE);

    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;
    private final LlmConnectionResolver llmConnectionResolver;
    private final LlmConnectionService llmConnectionService;

    public ModelConnectionCheckService(
            DataManager dataManager,
            SystemAuthenticator systemAuthenticator,
            LlmConnectionResolver llmConnectionResolver,
            LlmConnectionService llmConnectionService) {
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
        this.llmConnectionResolver = llmConnectionResolver;
        this.llmConnectionService = llmConnectionService;
    }

    public ModelConnectionCheckResult check(UUID modelConnectionId) {
        Objects.requireNonNull(modelConnectionId, "modelConnectionId");
        try {
            ModelConnection mc = dataManager.load(ModelConnection.class)
                    .id(modelConnectionId)
                    .fetchPlan(CONNECTION_FETCH)
                    .optional()
                    .orElse(null);
            if (mc == null) {
                return failure(NOT_FOUND, modelConnectionId);
            }
            LlmConnection llmRef = mc.getLlmConnection();
            if (llmRef == null || llmRef.getId() == null) {
                return failure(LLM_NOT_FOUND, modelConnectionId);
            }
            return systemAuthenticator.withSystem(() -> probe(mc, llmRef.getId()));
        } catch (Exception exception) {
            String message = sanitizeForUser(exception, null);
            LOG.warn("Model connection check failed id={}: {}", modelConnectionId, message);
            return new ModelConnectionCheckResult(false, 0L, null, null, message, false);
        }
    }

    private ModelConnectionCheckResult probe(ModelConnection mc, UUID llmId) {
        LlmConnection llm = dataManager.load(LlmConnection.class)
                .id(llmId)
                .fetchPlan(FetchPlan.BASE)
                .optional()
                .orElse(null);
        if (llm == null) {
            return failure(LLM_NOT_FOUND, mc.getId());
        }

        LlmConnectionSnapshot snapshot = llmConnectionResolver.toSnapshot(llm);
        String apiKey = snapshot.apiKey();
        if (Objects.equals(apiKey, LlmConnectionSnapshot.REDACTED)) {
            apiKey = null;
        }

        boolean markedInactive = !Boolean.TRUE.equals(mc.getActive()) || !Boolean.TRUE.equals(llm.getEnabled());

        long startNanos = System.nanoTime();
        try {
            LlmChatResult chatResult =
                    llmConnectionService.chatWithResult(snapshot, null, PROBE_PROMPT);
            long latencyMs = Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
            String modelName = firstNonBlank(chatResult.model(), snapshot.chatModel());
            String excerpt = excerpt(chatResult.content(), apiKey);
            return new ModelConnectionCheckResult(true, latencyMs, modelName, excerpt, null, markedInactive);
        } catch (Exception exception) {
            long latencyMs = Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
            String message = sanitizeForUser(exception, apiKey);
            LOG.warn("Model connection check failed id={}: {}", mc.getId(), message);
            return new ModelConnectionCheckResult(false, latencyMs, null, null, message, markedInactive);
        }
    }

    private ModelConnectionCheckResult failure(String message, UUID modelConnectionId) {
        LOG.warn("Model connection check failed id={}: {}", modelConnectionId, message);
        return new ModelConnectionCheckResult(false, 0L, null, null, message, false);
    }

    private static String sanitizeForUser(Exception exception, @Nullable String apiKey) {
        String message = LlmConnectionService.describeFailure(exception, apiKey);
        if (apiKey != null && !apiKey.isBlank()) {
            message = message.replace(apiKey, "***");
        }
        message = message.replaceAll("\\s+", " ").trim();
        if (message.length() > ERROR_MAX_LENGTH) {
            message = message.substring(0, ERROR_MAX_LENGTH);
        }
        if (message.isBlank()) {
            return UNKNOWN_ERROR;
        }
        return message;
    }

    @Nullable
    private String excerpt(@Nullable String content, @Nullable String apiKey) {
        if (content == null || content.isBlank()) {
            return null;
        }
        String sanitized = LlmConnectionService.sanitize(content, apiKey);
        sanitized = sanitized.replaceAll("\\s+", " ").trim();
        if (sanitized.length() <= EXCERPT_MAX_LENGTH) {
            return sanitized;
        }
        return sanitized.substring(0, EXCERPT_MAX_LENGTH);
    }

    @Nullable
    private static String firstNonBlank(@Nullable String primary, @Nullable String fallback) {
        if (primary != null && !primary.isBlank()) {
            return primary;
        }
        if (fallback != null && !fallback.isBlank()) {
            return fallback;
        }
        return null;
    }
}
