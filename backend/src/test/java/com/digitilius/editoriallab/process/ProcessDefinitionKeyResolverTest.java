// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProcessDefinitionKeyResolverTest {

    @Mock
    EngineClient engineClient;

    @InjectMocks
    ProcessDefinitionKeyResolver resolver;

    @Test
    void derivesKeyFromProcessDefinitionIdWhenKeyMissing() {
        when(engineClient.getProcessInstance("pi-1"))
                .thenReturn(Optional.of(new EngineProcessInstance(
                        "pi-1", null, null, "translationCycle:9:xyz", null, false)));

        assertThat(resolver.resolve("pi-1")).contains(TranslationCycleProcess.PROCESS_KEY);
    }

    @Test
    void resolveOrMvpForChecksFallsBackWithWarningPath() {
        when(engineClient.getProcessInstance("missing")).thenReturn(Optional.empty());
        when(engineClient.getHistoricProcessInstance("missing")).thenReturn(Optional.empty());

        assertThat(resolver.resolveOrMvpForChecks("missing")).isEqualTo(ArticleCycleProcess.PROCESS_KEY);
    }
}