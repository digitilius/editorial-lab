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
    void classpathBpmnMatchesDesignCopy() throws Exception {
        byte[] deployed;
        try (InputStream in = new ClassPathResource(FirstSliceProcess.RESOURCE).getInputStream()) {
            deployed = in.readAllBytes();
        }
        byte[] design = Files.readAllBytes(Path.of("..", "docs", "process", "first-slice.bpmn"));
        assertThat(deployed).isEqualTo(design);
    }

    @Test
    void classpathArticleCycleBpmnMatchesDesignCopy() throws Exception {
        try (InputStream in = new ClassPathResource("processes/article-cycle.bpmn").getInputStream()) {
            assertThat(in.readAllBytes())
                    .isEqualTo(Files.readAllBytes(Path.of("..", "docs", "process", "article-cycle.bpmn")));
        }
    }
}
