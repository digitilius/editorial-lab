// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import java.time.Duration;

@FunctionalInterface
interface Sleeper {

    void sleep(Duration duration) throws InterruptedException;
}