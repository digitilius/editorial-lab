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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
class SseStreamE2eTest extends SseStreamE2eSupport {

    @BeforeEach
    void setUp() throws Exception {
        prepareFixture();
    }

    @AfterEach
    void tearDown() {
        disposeFixture();
    }

    @Test
    void patchArticleEmitsArticleChangedOnOfficeMemberStream() throws Exception {
        try (SseTestClient editorStream = openStream(editor, null)) {
            patchArticleAndExpectChanged(author, editor, editorStream, "Title after PATCH");
        }
    }

    @Test
    void reconnectWithLastEventIdReplaysMissedEventsInOrder() throws Exception {
        String firstId;
        try (SseTestClient editorStream = openStream(editor, null)) {
            SseTestClient.Frame first = patchArticleAndExpectChanged(author, editor, editorStream, "Reconnect first");
            firstId = first.id();
        }

        patchArticleOnly(author, "Reconnect missed one");
        patchArticleOnly(author, "Reconnect missed two");

        try (SseTestClient editorStream = openStream(editor, firstId)) {
            SseTestClient.Frame replayedOne = editorStream.nextEvent(10_000);
            SseTestClient.Frame replayedTwo = editorStream.nextEvent(10_000);
            assertThat(replayedOne).isNotNull();
            assertThat(replayedTwo).isNotNull();
            long id1 = eventIdAsLong(replayedOne.id());
            long id2 = eventIdAsLong(replayedTwo.id());
            long seen = eventIdAsLong(firstId);
            assertThat(id1).isGreaterThan(seen);
            assertThat(id2).isGreaterThan(id1);
            assertArticleChangedFrame(replayedOne);
            assertArticleChangedFrame(replayedTwo);

            SseTestClient.Frame live = patchArticleAndExpectChanged(author, editor, editorStream, "Reconnect live");
            assertThat(eventIdAsLong(live.id())).isGreaterThan(id2);
        }
    }

    @Test
    void visibilityRulesFilterLiveDelivery() throws Exception {
        try (SseTestClient outsiderStream = openStream(outsider, null);
                SseTestClient otherAuthorStream = openStream(otherAuthor, null);
                SseTestClient editorStream = openStream(editor, null);
                ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {

            List<Callable<SseTestClient.Frame>> waits = List.of(
                    () -> outsiderStream.nextEvent(3_000),
                    () -> otherAuthorStream.nextEvent(3_000),
                    () -> editorStream.nextEvent(10_000));
            List<Future<SseTestClient.Frame>> futures = new ArrayList<>();
            for (Callable<SseTestClient.Frame> wait : waits) {
                futures.add(pool.submit(wait));
            }

            patchArticleOnly(author, "Visibility probe");

            assertThat(futures.get(0).get(15, TimeUnit.SECONDS)).isNull();
            assertThat(futures.get(1).get(15, TimeUnit.SECONDS)).isNull();
            SseTestClient.Frame editorFrame = futures.get(2).get(15, TimeUnit.SECONDS);
            assertThat(editorFrame).isNotNull();
            assertArticleChangedFrame(editorFrame);
        }
    }
}