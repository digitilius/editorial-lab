// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import com.digitilius.editoriallab.entity.Purpose;

import java.util.UUID;

/** Optional spending guard for shared (non-BYOK) model usage. */
public interface QuotaHook {

    QuotaDecision canSpend(UUID officeId, Purpose purpose, boolean ownKey);
}