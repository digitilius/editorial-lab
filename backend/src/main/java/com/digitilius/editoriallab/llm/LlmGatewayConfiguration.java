// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
@EnableConfigurationProperties({LlmRetryProperties.class, LlmStreamProperties.class, ByokKeyFailedEventProperties.class})
public class LlmGatewayConfiguration {

    @Bean
    Clock llmGatewayClock() {
        return Clock.systemUTC();
    }
}