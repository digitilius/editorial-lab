// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import com.digitilius.editoriallab.process.ArticleCycleProcess;
import com.digitilius.editoriallab.process.DigestCycleProcess;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class ExternalWorkerContextSmokeTest {

    @Autowired
    ExternalJobRunner runner;

    @Autowired
    ExternalJobHandlerRegistry registry;

    @Test
    void contextLoadsExternalWorkerBeans() {
        assertThat(runner).isNotNull();
        assertThat(registry).isNotNull();
        assertThat(registry.isEmpty()).isFalse();
        assertThat(registry.topics())
                .contains(ArticleCycleProcess.TOPIC_CHECKS_ENQUEUE, DigestCycleProcess.TOPIC_DIGEST_COLLECT);
    }
}