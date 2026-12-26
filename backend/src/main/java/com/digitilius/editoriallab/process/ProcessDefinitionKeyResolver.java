// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

/**
 * Resolves {@code processDefinitionKey} from a running or historic process instance.
 */
@Component
public class ProcessDefinitionKeyResolver {

    private static final Logger log = LoggerFactory.getLogger(ProcessDefinitionKeyResolver.class);

    private final EngineClient engineClient;

    public ProcessDefinitionKeyResolver(EngineClient engineClient) {
        this.engineClient = engineClient;
    }

  /** Running instance first, then historic; empty when the instance is unknown or has no key. */
    public Optional<String> resolve(String processInstanceId) {
        Optional<EngineProcessInstance> running = engineClient.getProcessInstance(processInstanceId);
        Optional<String> fromRunning = running.flatMap(ProcessDefinitionKeyResolver::keyFromProcessInstance);
        if (fromRunning.isPresent()) {
            return fromRunning;
        }
        return engineClient.getHistoricProcessInstance(processInstanceId)
                .flatMap(ProcessDefinitionKeyResolver::keyFromHistoric);
    }

    /**
     * Resolves the key for check-wave routing; falls back to MVP and logs when resolution fails so enqueue
     * never breaks the MVP article cycle.
     */
    public String resolveOrMvpForChecks(String processInstanceId) {
        Optional<String> resolved = resolve(processInstanceId);
        if (resolved.isPresent()) {
            return resolved.get();
        }
        log.warn(
                "Could not resolve process definition key for instance {}; using {} for checks.enqueue",
                processInstanceId,
                ArticleCycleProcess.PROCESS_KEY);
        return ArticleCycleProcess.PROCESS_KEY;
    }

    private static Optional<String> keyFromProcessInstance(EngineProcessInstance instance) {
        Optional<String> key = normalizeKey(instance.processDefinitionKey());
        if (key.isPresent()) {
            return key;
        }
        return keyFromDefinitionId(instance.processDefinitionId());
    }

    private static Optional<String> keyFromHistoric(EngineHistoricProcessInstance instance) {
        Optional<String> key = normalizeKey(instance.processDefinitionKey());
        if (key.isPresent()) {
            return key;
        }
        return keyFromDefinitionId(instance.processDefinitionId());
    }

    private static Optional<String> keyFromDefinitionId(@Nullable String processDefinitionId) {
        if (processDefinitionId == null || processDefinitionId.isBlank()) {
            return Optional.empty();
        }
        int colon = processDefinitionId.indexOf(':');
        String candidate = colon > 0 ? processDefinitionId.substring(0, colon) : processDefinitionId;
        return normalizeKey(candidate);
    }

    private static Optional<String> normalizeKey(@Nullable String key) {
        if (key == null || key.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(key.strip());
    }
}