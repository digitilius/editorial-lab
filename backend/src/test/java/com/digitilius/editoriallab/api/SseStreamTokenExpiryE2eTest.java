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
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ExtendWith({AuthenticatedAsAdmin.class, OutputCaptureExtension.class})
@TestPropertySource(properties =
        "spring.security.oauth2.authorizationserver.client.editorial-lab-spa.token.access-token-time-to-live=3s")
class SseStreamTokenExpiryE2eTest extends SseStreamE2eSupport {

    @BeforeEach
    void setUp() throws Exception {
        prepareFixture();
    }

    @AfterEach
    void tearDown() {
        disposeFixture();
    }

    @Test
    void streamClosesAtTokenExpiryAndReconnectWorks(CapturedOutput output) throws Exception {
        String lastEventId;
        try (SseTestClient stream = openStream(editor, null)) {
            SseTestClient.Frame frame = patchArticleAndExpectChanged(author, editor, stream, "Before expiry");
            lastEventId = frame.id();
            assertThat(stream.awaitEnd(15_000)).isTrue();
        }

        patchArticleOnly(author, "While disconnected after expiry");

        try (SseTestClient stream = openStream(editor, lastEventId)) {
            SseTestClient.Frame replayed = stream.nextEvent(10_000);
            assertThat(replayed).isNotNull();
            assertArticleChangedFrame(replayed);
            assertThat(eventIdAsLong(replayed.id())).isGreaterThan(eventIdAsLong(lastEventId));
        }

        String logs = output.getOut() + output.getErr();
        assertThat(logs).doesNotContain("response already committed");
        assertThat(logs).doesNotContain("AccessDeniedException");
    }
}