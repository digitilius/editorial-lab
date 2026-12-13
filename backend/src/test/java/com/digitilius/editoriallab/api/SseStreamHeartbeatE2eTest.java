// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.SseStreamE2eSupport;
import com.digitilius.editoriallab.test_support.SseTestClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
@TestPropertySource(properties = "jmix.sse.heartbeat-interval=1s")
class SseStreamHeartbeatE2eTest extends SseStreamE2eSupport {

    @BeforeEach
    void setUp() throws Exception {
        prepareFixture();
    }

    @AfterEach
    void tearDown() {
        disposeFixture();
    }

    @Test
    void heartbeatPingCommentAppearsInStream() throws Exception {
        try (SseTestClient stream = openStream(editor, null)) {
            assertThat(stream.nextComment("ping", 5_000)).isNotNull();
        }
    }
}