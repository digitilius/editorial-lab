// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.bootstrap;

import com.digitilius.editoriallab.config.FirstSliceSeedProperties;
import com.digitilius.editoriallab.service.FirstSliceSeedService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Runs the first-slice seed after the application context is ready.
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
public class FirstSliceSeedRunner implements ApplicationRunner {

    private final FirstSliceSeedProperties properties;
    private final FirstSliceSeedService seedService;

    public FirstSliceSeedRunner(FirstSliceSeedProperties properties, FirstSliceSeedService seedService) {
        this.properties = properties;
        this.seedService = seedService;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!properties.isEnabled()) {
            return;
        }
        seedService.runSeed();
    }
}