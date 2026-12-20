// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

import com.digitilius.editoriallab.process.EngineExternalJob;

import java.util.Map;
import java.util.UUID;

/** Package-private {@link ExternalJobContext} built from an acquired job payload. */
final class ExternalJobContextImpl implements ExternalJobContext {

    private final EngineExternalJob job;
    private final int normalizedRetries;
    private final Map<String, Object> variables;

    ExternalJobContextImpl(EngineExternalJob job, EngineWorkerProperties workerProperties) {
        this.job = job;
        this.normalizedRetries = job.retries() != null ? job.retries() : workerProperties.getDefaultRetries();
        this.variables = job.variableMap();
    }

    @Override
    public EngineExternalJob job() {
        return job;
    }

    @Override
    public String jobId() {
        return job.id();
    }

    @Override
    public String elementId() {
        return job.elementId();
    }

    @Override
    public String processInstanceId() {
        return job.processInstanceId();
    }

    @Override
    public String tenantId() {
        return job.tenantId();
    }

    @Override
    public UUID officeId() {
        return UUID.fromString(tenantId());
    }

    @Override
    public UUID articleId() {
        Object raw = variables.get("articleId");
        if (raw == null) {
            throw new IllegalStateException("External job " + jobId() + " has no articleId variable");
        }
        String text = raw.toString().trim();
        if (text.isEmpty()) {
            throw new IllegalStateException("External job " + jobId() + " has blank articleId variable");
        }
        return UUID.fromString(text);
    }

    @Override
    public Map<String, Object> variables() {
        return variables;
    }

    @Override
    public int remainingRetries() {
        return normalizedRetries;
    }
}