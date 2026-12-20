// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import com.digitilius.editoriallab.entity.Purpose;

import java.util.UUID;

/** Billing, audit, and correlation context for a single gateway invocation. */
public record CallContext(
        UUID officeId,
        UUID articleId,
        UUID runId,
        String blockId,
        UUID membershipId,
        Purpose purpose,
        String correlationId) {}