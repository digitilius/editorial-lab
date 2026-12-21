// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.support;

import com.digitilius.editoriallab.checks.model.BlockScope;
import com.digitilius.editoriallab.entity.CheckType;
import java.util.Set;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

@TestConfiguration
public class Step49CheckBlocksTestConfiguration {

    public static final String BLOCK_SKIP_PROMPT_ID = "step49.skip.no_prompt";
    public static final String BLOCK_SKIP_INPUT_ID = "step49.skip.no_input";
    public static final String BLOCK_OK_ID = "step49.risks.ok";

    @Bean
    Step39ConfigurableCheckBlock step49SkipPromptBlock() {
        return new Step39ConfigurableCheckBlock(Step39ConfigurableCheckBlock.descriptor(
                BLOCK_SKIP_PROMPT_ID, CheckType.RISKS, BlockScope.DOCUMENT, Set.of("missing.code")));
    }

    @Bean
    Step39ConfigurableCheckBlock step49SkipInputBlock() {
        return new Step39ConfigurableCheckBlock(Step39ConfigurableCheckBlock.descriptor(
                BLOCK_SKIP_INPUT_ID, CheckType.RISKS, BlockScope.DOCUMENT));
    }

    @Bean
    Step39ConfigurableCheckBlock step49OkBlock() {
        return new Step39ConfigurableCheckBlock(
                Step39ConfigurableCheckBlock.descriptor(BLOCK_OK_ID, CheckType.RISKS, BlockScope.DOCUMENT));
    }
}