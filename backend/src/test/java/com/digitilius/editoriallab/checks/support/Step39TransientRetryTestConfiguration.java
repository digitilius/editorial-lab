// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.support;

import com.digitilius.editoriallab.checks.model.BlockScope;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

@TestConfiguration
public class Step39TransientRetryTestConfiguration {

    @Bean
    Step39ConfigurableCheckBlock step39TransientBlock() {
        return new Step39ConfigurableCheckBlock(Step39ConfigurableCheckBlock.descriptor(
                Step39CheckBlocksTestConfiguration.BLOCK_TRANSIENT_ID,
                com.digitilius.editoriallab.entity.CheckType.RISKS,
                BlockScope.DOCUMENT));
    }

    @Bean
    Step39ConfigurableCheckBlock step39InvalidBlock() {
        return new Step39ConfigurableCheckBlock(Step39ConfigurableCheckBlock.descriptor(
                Step39CheckBlocksTestConfiguration.BLOCK_INVALID_ID,
                com.digitilius.editoriallab.entity.CheckType.RISKS,
                BlockScope.DOCUMENT));
    }
}