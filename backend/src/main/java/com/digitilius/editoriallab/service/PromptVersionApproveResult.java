// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.PromptVersion;

/**
 * Result of approving a prompt version, including whether reviewer and author are the same user.
 */
public record PromptVersionApproveResult(PromptVersion version, boolean reviewerEqualsAuthor) {
}