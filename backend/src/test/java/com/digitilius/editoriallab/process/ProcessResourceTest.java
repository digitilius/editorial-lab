// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The deployed BPMN must stay identical to the design copy in {@code docs/process}.
 */
class ProcessResourceTest {

    @Test
    void classpathArticleCycleBpmnMatchesDesignCopy() throws Exception {
        try (InputStream in = new ClassPathResource(ArticleCycleProcess.RESOURCE).getInputStream()) {
            assertThat(in.readAllBytes())
                    .isEqualTo(Files.readAllBytes(Path.of("..", "docs", "process", "article-cycle.bpmn")));
        }
    }
}
