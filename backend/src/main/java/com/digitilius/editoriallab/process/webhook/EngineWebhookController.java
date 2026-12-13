// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.webhook;

import com.digitilius.editoriallab.process.EngineException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.Nullable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Receives task events from flowable-engine at {@code POST /engine/webhooks}. This endpoint is not part
 * of the public API ({@code /api/v1}): it has no user authentication and accepts only requests signed
 * with the shared secret.
 *
 * <p>Answers: 204 processed, repeated or about an unknown article; 401 without a valid signature; 400
 * for an unusable body; 413 for a body over 256 KiB; 503 when the engine cannot be read, so the engine
 * retries the delivery.
 */
@RestController
public class EngineWebhookController {

    public static final String PATH = "/engine/webhooks";
    static final int MAX_BODY_BYTES = 256 * 1024;

    private static final Logger log = LoggerFactory.getLogger(EngineWebhookController.class);

    private final WebhookSignatureVerifier verifier;
    private final EngineWebhookService service;

    public EngineWebhookController(WebhookSignatureVerifier verifier, EngineWebhookService service) {
        this.verifier = verifier;
        this.service = service;
    }

    @PostMapping(PATH)
    public ResponseEntity<Void> receive(@RequestHeader(name = "X-Webhook-Signature", required = false) @Nullable String signature,
                                        @RequestHeader(name = "X-Webhook-Event-Id", required = false) @Nullable String eventId,
                                        @RequestBody(required = false) @Nullable byte[] body) {
        byte[] raw = body == null ? new byte[0] : body;
        if (raw.length > MAX_BODY_BYTES) {
            return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).build();
        }
        if (!verifier.verify(raw, signature)) {
            log.warn("Engine webhook {} rejected: missing or invalid signature", eventId);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        try {
            service.handle(raw, eventId);
            return ResponseEntity.noContent().build();
        } catch (InvalidWebhookException e) {
            log.warn("Engine webhook {} rejected: {}", eventId, e.getMessage());
            return ResponseEntity.badRequest().build();
        } catch (EngineException e) {
            log.warn("Engine webhook {} not processed, the engine will retry: {}", eventId, e.getMessage());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
    }
}
