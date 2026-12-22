// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

@TestConfiguration
public class Step66FactsSourcesTestFakes {

    @Bean("step66FakeLlmGateway")
    @Primary
    FakeLlmGateway fakeLlmGateway() {
        return new FakeLlmGateway();
    }
}
