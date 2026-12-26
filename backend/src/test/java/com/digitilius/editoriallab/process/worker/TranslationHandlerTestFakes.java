// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

import com.digitilius.editoriallab.checks.support.FakeLlmGateway;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

@TestConfiguration
public class TranslationHandlerTestFakes {

    @Bean
    @Primary
    FakeLlmGateway translationHandlerFakeLlmGateway() {
        return new FakeLlmGateway();
    }
}