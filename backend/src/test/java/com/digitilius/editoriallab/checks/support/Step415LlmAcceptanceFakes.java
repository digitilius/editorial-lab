// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.support;

import com.digitilius.editoriallab.checks.input.SourceDocTextProvider;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

@TestConfiguration
public class Step415LlmAcceptanceFakes {

    @Bean("step415FakeLlmGateway")
    @Primary
    FakeLlmGateway fakeLlmGateway() {
        return new FakeLlmGateway();
    }

    @Bean
    Step415MutableSourceProvider mutableSourceProvider() {
        return new Step415MutableSourceProvider();
    }

    @Bean
    @Primary
    SourceDocTextProvider sourceDocTextProvider(Step415MutableSourceProvider holder) {
        return holder;
    }
}