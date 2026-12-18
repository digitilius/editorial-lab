// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.queue;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * No-op worker for sub-issue 3.8; replaced by the real check engine in 3.9 (#189).
 */
@Component
public class PlaceholderCheckBlockJobHandler implements CheckBlockJobHandler {

    private static final Logger log = LoggerFactory.getLogger(PlaceholderCheckBlockJobHandler.class);

    private final CheckBlockJobPayloadCodec codec;

    public PlaceholderCheckBlockJobHandler(CheckBlockJobPayloadCodec codec) {
        this.codec = codec;
    }

    @Override
    public void execute(byte[] payload) {
        CheckBlockJobPayload job = codec.decode(payload);
        log.debug("Placeholder check block job: runId={}, blockId={}", job.checkRunId(), job.blockDescriptorId());
    }
}