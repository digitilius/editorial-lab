// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.support;

import com.digitilius.editoriallab.checks.model.BlockScope;
import com.digitilius.editoriallab.checks.spi.CheckBlock;
import com.digitilius.editoriallab.entity.CheckType;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

@TestConfiguration
public class Step39CheckBlocksTestConfiguration {

    public static final String BLOCK_OK_ID = "step39.risks.ok";
    public static final String BLOCK_FAIL_ID = "step39.risks.fail";
    public static final String BLOCK_TRANSIENT_ID = "step39.risks.transient";
    public static final String BLOCK_INVALID_ID = "step39.risks.invalid";
    public static final String BLOCK_DOC_ID = "step39.risks.document";

    @Bean
    Step39ConfigurableCheckBlock step39OkBlock() {
        return new Step39ConfigurableCheckBlock(
                Step39ConfigurableCheckBlock.descriptor(BLOCK_OK_ID, CheckType.RISKS, BlockScope.DOCUMENT));
    }

    @Bean
    Step39ConfigurableCheckBlock step39FailBlock() {
        return new Step39ConfigurableCheckBlock(
                Step39ConfigurableCheckBlock.descriptor(BLOCK_FAIL_ID, CheckType.RISKS, BlockScope.DOCUMENT));
    }

    @Bean
    Step39ConfigurableCheckBlock step39DocBlock() {
        return new Step39ConfigurableCheckBlock(
                Step39ConfigurableCheckBlock.descriptor(BLOCK_DOC_ID, CheckType.RISKS, BlockScope.DOCUMENT));
    }
}