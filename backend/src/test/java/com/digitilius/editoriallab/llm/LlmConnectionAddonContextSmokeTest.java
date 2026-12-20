// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import io.jmix.core.DataManager;
import io.jmix.core.security.SystemAuthenticator;
import online.digitilius.llmconnection.entity.LlmConnection;
import online.digitilius.llmconnection.service.LlmConnectionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class LlmConnectionAddonContextSmokeTest {

    @Autowired
    LlmConnectionService llmConnectionService;

    @Autowired
    DataManager dataManager;

    @Autowired
    SystemAuthenticator systemAuthenticator;

    @Test
    void contextLoadsWithLlmConnectionAddon() {
        assertThat(llmConnectionService).isNotNull();
        assertThat(systemAuthenticator.withSystem(() -> dataManager.load(LlmConnection.class).all().list())).isNotNull();
    }
}