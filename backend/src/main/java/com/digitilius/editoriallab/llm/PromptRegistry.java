// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import com.digitilius.editoriallab.entity.PromptVersion;

import java.util.UUID;

/** Loads the approved prompt version for a code, preferring the office over the platform catalog. */
public interface PromptRegistry {

    PromptVersion approved(String code, UUID officeId) throws PromptNotApprovedException;
}