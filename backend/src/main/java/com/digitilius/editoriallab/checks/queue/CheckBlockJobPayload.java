// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.queue;

import java.util.UUID;

public record CheckBlockJobPayload(UUID checkRunId, String blockDescriptorId) {}