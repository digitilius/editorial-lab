// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.spi;

import com.digitilius.editoriallab.llm.CallContext;
import com.digitilius.editoriallab.llm.LlmGateway;
import java.time.Clock;
import org.slf4j.Logger;

/**
 * Execution context provided by the check engine.
 */
public interface BlockContext {

    LlmGateway llm();

    Clock clock();

    boolean cancelled();

    Logger log();

    CallContext callContext();
}