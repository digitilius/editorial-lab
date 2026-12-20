// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

import org.springframework.context.ApplicationContext;

/**
 * Lets integration tests outside this package invoke {@link ExternalJobRunner#pollOnce()}.
 */
public final class EngineExternalJobTestDriver {

    private EngineExternalJobTestDriver() {}

    public static void pollOnce(ApplicationContext context) {
        context.getBean(ExternalJobRunner.class).pollOnce();
    }
}
