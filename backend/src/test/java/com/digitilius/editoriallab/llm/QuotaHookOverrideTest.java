// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import com.digitilius.editoriallab.entity.Purpose;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "spring.main.allow-bean-definition-overriding=true")
@Import(QuotaHookOverrideTest.DenyConfiguration.class)
@ActiveProfiles("test")
class QuotaHookOverrideTest {

    @Autowired
    QuotaHook quotaHook;

    @Test
    void primaryBeanOverridesAllowAll() {
        assertThat(quotaHook.canSpend(UUID.randomUUID(), Purpose.CHAT, true)).isEqualTo(QuotaDecision.DENY);
    }

    @TestConfiguration
    static class DenyConfiguration {

        @Bean("invitedOfficeQuotaHook")
        @Primary
        QuotaHook denyingQuotaHook() {
            return (officeId, purpose, ownKey) -> QuotaDecision.DENY;
        }
    }
}