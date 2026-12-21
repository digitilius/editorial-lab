// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.exception;

import com.digitilius.editoriallab.checks.engine.CheckRunReportService;

/** Signals a terminal skipped block outcome (no findings). */
public final class BlockSkipException extends CheckBlockException {

    public static final String SKIPPED_NO_INPUT = CheckRunReportService.SKIPPED_NO_INPUT;

    private final String blockStatus;

    public BlockSkipException(String blockStatus, String message) {
        super(message);
        this.blockStatus = blockStatus;
    }

    public String blockStatus() {
        return blockStatus;
    }
}