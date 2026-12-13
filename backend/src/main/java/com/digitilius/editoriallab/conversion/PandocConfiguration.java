// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.conversion;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.ObjectMapper;

/**
 * Registers {@link PandocRunner} with its settings.
 */
@Configuration
@EnableConfigurationProperties(PandocProperties.class)
public class PandocConfiguration {

    @Bean
    public PandocRunner pandocRunner(PandocProperties properties, ObjectMapper objectMapper) {
        return new PandocRunner(properties, objectMapper);
    }
}
