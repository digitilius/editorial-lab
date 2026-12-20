// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum EventType implements EnumClass<String> {

    ARTICLE_CREATED("article.created"),
    ARTICLE_CHANGED("article.changed"),
    ACTION_CREATED("action.created"),
    CHAT_MESSAGE("chat.message"),
    CHAT_DELTA("chat.delta"),
    VERSION_COMMITTED("version.committed"),
    ARTICLE_HANDED_OVER("article.handed_over"),
    RUN_STARTED("run.started"),
    RUN_FINISHED("run.finished"),
    RUN_FAILED("run.failed"),
    FINDING_DECIDED("finding.decided"),
    STATE_CHANGED("state.changed"),
    EXPORTED("exported"),
    PUBLISHED("published"),
    REJECTED("rejected"),
    DICTIONARY_CHANGED("dictionary.changed"),
    SETTINGS_CHANGED("settings.changed"),
    BYOK_KEY_FAILED("byok.key.failed");

    private final String id;

    EventType(String id) {
        this.id = id;
    }

    @Override
    public String getId() {
        return id;
    }

    @Nullable
    public static EventType fromId(String id) {
        for (EventType type : EventType.values()) {
            if (type.getId().equals(id)) {
                return type;
            }
        }
        return null;
    }
}