// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.model;

import java.util.UUID;

/** Approved prompt version resolved for a check run. */
public record PromptVersionRef(UUID promptVersionId, String promptCode, int versionNumber, String model) {}