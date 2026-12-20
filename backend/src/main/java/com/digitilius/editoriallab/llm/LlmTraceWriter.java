// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import com.digitilius.editoriallab.entity.LlmTrace;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.PromptVersion;
import com.digitilius.editoriallab.entity.UsageRecord;
import io.jmix.core.DataManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
class LlmTraceWriter {

    static final String MARKER_SYSTEM = "--- system ---";
    static final String MARKER_USER = "--- user ---";
    static final String LLM_TRACE_WRITE_FAILED = "llmTraceWriteFailed";

    private static final Logger LOG = LoggerFactory.getLogger(LlmTraceWriter.class);

    private final DataManager dataManager;

    LlmTraceWriter(DataManager dataManager) {
        this.dataManager = dataManager;
    }

    void write(
            CallContext ctx,
            UsageRecord usageRecord,
            PromptVersion promptVersion,
            int attempt,
            String model,
            String systemPrompt,
            String userPrompt,
            String content) {
        UUID officeId = ctx.officeId();
        if (officeId == null) {
            return;
        }
        if (!isTraceEnabled(officeId)) {
            return;
        }
        try {
            LlmTrace trace = dataManager.create(LlmTrace.class);
            trace.setOffice(usageRecord.getOffice());
            trace.setUsageRecord(usageRecord);
            trace.setCorrelationId(ctx.correlationId());
            trace.setPromptVersion(promptVersion);
            trace.setModel(model);
            trace.setRequest(formatRequest(systemPrompt, userPrompt));
            trace.setResponse(content);
            trace.setAt(usageRecord.getAt());
            dataManager.save(trace);
        } catch (Exception failure) {
            LOG.warn(
                    "event=llmTraceWriteFailed correlationId={} officeId={} attempt={} errorCode={}",
                    ctx.correlationId(),
                    officeId,
                    attempt,
                    LLM_TRACE_WRITE_FAILED);
        }
    }

    static String formatRequest(String systemPrompt, String userPrompt) {
        return MARKER_SYSTEM + "\n" + nullToEmpty(systemPrompt) + "\n" + MARKER_USER + "\n" + nullToEmpty(userPrompt);
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private boolean isTraceEnabled(UUID officeId) {
        OfficeSettings settings = dataManager.load(OfficeSettings.class)
                .query("select s from editlab_OfficeSettings s where s.office.id = :officeId")
                .parameter("officeId", officeId)
                .optional()
                .orElse(null);
        return settings != null && Boolean.TRUE.equals(settings.getLlmTraceEnabled());
    }
}