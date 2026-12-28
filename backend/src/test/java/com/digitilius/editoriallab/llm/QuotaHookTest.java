// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import com.digitilius.editoriallab.entity.Purpose;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class QuotaHookTest {

    @Autowired
    QuotaHook quotaHook;

    @Test
    void primaryHookAllowsSpendForUnknownOffice() {
        assertThat(quotaHook).isInstanceOf(InvitedOfficeQuotaHook.class);
        assertThat(quotaHook.canSpend(UUID.randomUUID(), Purpose.CHECK, false)).isEqualTo(QuotaDecision.ALLOW);
    }
}