// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.translation;

import com.digitilius.editoriallab.entity.Event;
import com.digitilius.editoriallab.entity.EventType;
import io.jmix.core.DataManager;
import io.jmix.core.security.SystemAuthenticator;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component("editlab_TranslationReviseJobIdempotency")
public class TranslationReviseJobIdempotency {

    public static final String PAYLOAD_EXTERNAL_JOB_ID = "externalJobId";

    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;
    private final ObjectMapper objectMapper;

    public TranslationReviseJobIdempotency(
            DataManager dataManager, SystemAuthenticator systemAuthenticator, ObjectMapper objectMapper) {
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
        this.objectMapper = objectMapper;
    }

    public boolean isAlreadyCommittedForJob(UUID articleId, String externalJobId) {
        return systemAuthenticator.withSystem(() -> {
            List<Event> events = dataManager.load(Event.class)
                    .query("select e from editlab_Event e where e.article.id = :articleId and e.type = :type "
                            + "order by e.at desc")
                    .parameter("articleId", articleId)
                    .parameter("type", EventType.VERSION_COMMITTED.getId())
                        .list();
            for (Event event : events) {
                if (matchesJobId(event.getPayload(), externalJobId)) {
                    return true;
                }
            }
            return false;
        });
    }

    private boolean matchesJobId(String payload, String externalJobId) {
        if (payload == null || payload.isBlank()) {
            return false;
        }
        try {
            JsonNode node = objectMapper.readTree(payload);
            JsonNode job = node.get(PAYLOAD_EXTERNAL_JOB_ID);
            return job != null && job.isString() && externalJobId.equals(job.asString());
        } catch (JacksonException e) {
            return false;
        }
    }
}