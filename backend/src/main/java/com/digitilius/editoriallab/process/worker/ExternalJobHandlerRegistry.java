// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
class ExternalJobHandlerRegistry {

    private final Map<String, ExternalJobHandler> handlersByTopic;

    ExternalJobHandlerRegistry(List<ExternalJobHandler> handlers) {
        Map<String, ExternalJobHandler> map = new LinkedHashMap<>();
        for (ExternalJobHandler handler : handlers) {
            String topic = handler.topic();
            if (map.containsKey(topic)) {
                throw new IllegalStateException("Duplicate external job handler topic: " + topic);
            }
            map.put(topic, handler);
        }
        this.handlersByTopic = Map.copyOf(map);
    }

    boolean isEmpty() {
        return handlersByTopic.isEmpty();
    }

    List<String> topics() {
        return handlersByTopic.keySet().stream().sorted().toList();
    }

    ExternalJobHandler require(String topic) {
        ExternalJobHandler handler = handlersByTopic.get(topic);
        if (handler == null) {
            throw new IllegalStateException("No external job handler for topic: " + topic);
        }
        return handler;
    }
}
