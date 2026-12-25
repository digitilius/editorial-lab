// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.validation;

import com.digitilius.editoriallab.process.ArticleCycleProcess;
import com.digitilius.editoriallab.process.DigestCycleProcess;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class ProcessBpmnValidatorRegistryTest {

    @Autowired
    ProcessBpmnValidatorRegistry registry;

    @Test
    void dispatchesMvpAndDigestValidators() throws IOException {
        String mvp = new String(
                getClass().getClassLoader().getResourceAsStream(ArticleCycleProcess.RESOURCE).readAllBytes(),
                StandardCharsets.UTF_8);
        assertThat(registry.validate(ArticleCycleProcess.PROCESS_KEY, mvp).errors()).isEmpty();

        String digest = new String(
                getClass().getClassLoader().getResourceAsStream("process/bpms-digest.bpmn").readAllBytes(),
                StandardCharsets.UTF_8);
        assertThat(registry.validate(DigestCycleProcess.PROCESS_KEY, digest).errors()).isEmpty();
    }
}