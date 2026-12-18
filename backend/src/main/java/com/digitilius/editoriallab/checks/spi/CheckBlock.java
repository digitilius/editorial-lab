// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.spi;

import com.digitilius.editoriallab.checks.exception.CheckBlockException;
import com.digitilius.editoriallab.checks.model.BlockDescriptor;
import com.digitilius.editoriallab.checks.model.BlockResult;
import com.digitilius.editoriallab.checks.model.CheckInput;

/**
 * Pure check step: input to result, no persistence or side effects beyond {@link BlockContext}.
 */
public interface CheckBlock {

    BlockDescriptor descriptor();

    BlockResult run(CheckInput input, BlockContext ctx) throws CheckBlockException;
}