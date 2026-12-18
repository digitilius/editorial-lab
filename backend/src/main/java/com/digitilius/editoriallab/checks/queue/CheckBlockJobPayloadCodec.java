// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.queue;

import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component
public class CheckBlockJobPayloadCodec {

    private final ObjectMapper objectMapper;

    public CheckBlockJobPayloadCodec(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public byte[] encode(CheckBlockJobPayload payload) {
        try {
            return objectMapper.writeValueAsBytes(payload);
        } catch (JacksonException e) {
            throw new IllegalStateException("Failed to encode check block job payload", e);
        }
    }

    public CheckBlockJobPayload decode(byte[] bytes) {
        try {
            return objectMapper.readValue(bytes, CheckBlockJobPayload.class);
        } catch (JacksonException e) {
            throw new IllegalArgumentException("Invalid check block job payload", e);
        }
    }
}