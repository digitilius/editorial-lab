// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.LlmTrace;
import io.jmix.core.DataManager;
import io.jmix.core.security.SystemAuthenticator;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.stereotype.Service;

@Service("editlab_LlmTracePurgeService")
public class LlmTracePurgeService {

    private final LlmTraceCleanupProperties properties;
    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;
    private final Clock clock;

    public LlmTracePurgeService(
            LlmTraceCleanupProperties properties,
            DataManager dataManager,
            SystemAuthenticator systemAuthenticator,
            Clock clock) {
        this.properties = properties;
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
        this.clock = clock;
    }

    public void runOnce() {
        systemAuthenticator.withSystem(() -> {
            purgeExpired(clock.instant());
            return null;
        });
    }

    public int purgeExpired(Instant now) {
        OffsetDateTime cutoff = OffsetDateTime.ofInstant(now.minus(properties.getRetention()), ZoneOffset.UTC);
        List<LlmTrace> expired = dataManager.load(LlmTrace.class)
                .query("select t from editlab_LlmTrace t where t.at < :cutoff")
                .parameter("cutoff", cutoff)
                .list();
        if (expired.isEmpty()) {
            return 0;
        }
        dataManager.remove(expired);
        return expired.size();
    }
}