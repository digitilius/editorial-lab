// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Purpose;
import com.digitilius.editoriallab.service.UsageMonthlyTotalsService;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Enforces monthly LLM spend caps for editorial offices created via invite links (shared keys only).
 */
@Component
@Primary
public class InvitedOfficeQuotaHook implements QuotaHook {

    private final DataManager dataManager;
    private final UsageMonthlyTotalsService usageMonthlyTotalsService;
    private final AllowAllQuotaHook allowAllQuotaHook;

    public InvitedOfficeQuotaHook(DataManager dataManager,
                                  UsageMonthlyTotalsService usageMonthlyTotalsService,
                                  AllowAllQuotaHook allowAllQuotaHook) {
        this.dataManager = dataManager;
        this.usageMonthlyTotalsService = usageMonthlyTotalsService;
        this.allowAllQuotaHook = allowAllQuotaHook;
    }

    @Override
    public QuotaDecision canSpend(UUID officeId, Purpose purpose, boolean ownKey) {
        if (ownKey) {
            return QuotaDecision.ALLOW;
        }
        EditorialOffice office = dataManager.unconstrained().load(EditorialOffice.class)
                .id(officeId)
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE)
                        .add("createdFromInvite", FetchPlan.INSTANCE_NAME))
                .optional()
                .orElse(null);
        if (office == null || office.getCreatedFromInvite() == null || office.getMonthlyLimitRub() == null) {
            return allowAllQuotaHook.canSpend(officeId, purpose, false);
        }
        BigDecimal spend = usageMonthlyTotalsService.spendRubCurrentMonthExcludingOwnKey(officeId);
        if (spend.compareTo(office.getMonthlyLimitRub()) >= 0) {
            return QuotaDecision.DENY;
        }
        return QuotaDecision.ALLOW;
    }
}