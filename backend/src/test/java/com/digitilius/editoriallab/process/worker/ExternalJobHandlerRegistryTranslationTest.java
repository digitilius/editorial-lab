// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

import com.digitilius.editoriallab.process.TranslationCycleProcess;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class ExternalJobHandlerRegistryTranslationTest {

    @Autowired
    ExternalJobHandlerRegistry registry;

    @Test
    void registryExposesTranslationTopics() {
        assertThat(registry.require(TranslationCycleProcess.TOPIC_TRANSLATION_DRAFT)).isNotNull();
        assertThat(registry.require(TranslationCycleProcess.TOPIC_TRANSLATION_REVISE)).isNotNull();
        assertThat(registry.topics())
                .contains(
                        TranslationCycleProcess.TOPIC_TRANSLATION_DRAFT,
                        TranslationCycleProcess.TOPIC_TRANSLATION_REVISE,
                        TranslationCycleProcess.TOPIC_PUBLISH_ARTICLE,
                        TranslationCycleProcess.TOPIC_GLOSSARY_APPLY);
    }
}