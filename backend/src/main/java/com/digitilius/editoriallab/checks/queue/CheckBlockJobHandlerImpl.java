// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.queue;

import com.digitilius.editoriallab.checks.engine.CheckBlockWorkerService;
import io.jmix.core.security.SystemAuthenticator;
import org.springframework.stereotype.Component;

@Component
public class CheckBlockJobHandlerImpl implements CheckBlockJobHandler {

    private final CheckBlockJobPayloadCodec codec;
    private final CheckBlockWorkerService workerService;
    private final SystemAuthenticator systemAuthenticator;

    public CheckBlockJobHandlerImpl(
            CheckBlockJobPayloadCodec codec,
            CheckBlockWorkerService workerService,
            SystemAuthenticator systemAuthenticator) {
        this.codec = codec;
        this.workerService = workerService;
        this.systemAuthenticator = systemAuthenticator;
    }

    @Override
    public void execute(byte[] payload, int consecutiveFailures) {
        CheckBlockJobPayload job = codec.decode(payload);
        systemAuthenticator.withSystem(() -> {
            workerService.executeBlock(job.checkRunId(), job.blockDescriptorId(), consecutiveFailures);
            return null;
        });
    }
}