// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import com.digitilius.editoriallab.entity.Purpose;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * MVP quota hook that always allows spending. Replace with a real implementation in production
 * (for example register it as {@code @Primary}).
 */
@Component
public class AllowAllQuotaHook implements QuotaHook {

    @Override
    public QuotaDecision canSpend(UUID officeId, Purpose purpose, boolean ownKey) {
        return QuotaDecision.ALLOW;
    }
}