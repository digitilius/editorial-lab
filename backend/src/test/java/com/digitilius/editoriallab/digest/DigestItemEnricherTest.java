// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.digest;

import com.digitilius.editoriallab.digest.llm.DigestItemEnricherRequestBuilder;
import com.digitilius.editoriallab.digest.llm.DigestSchemaLoader;
import com.digitilius.editoriallab.llm.LlmException;
import com.digitilius.editoriallab.checks.support.FakeLlmGateway;
import tools.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DigestItemEnricherTest {

    private final FakeLlmGateway llm = new FakeLlmGateway();
    private final DigestItemEnricher enricher =
            new DigestItemEnricher(llm, new DigestItemEnricherRequestBuilder(new DigestSchemaLoader()));
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void reset() {
        llm.reset();
    }

    @Test
    void mapsBatchResponseByIndex() throws Exception {
        var batch = List.of(item(0), item(1));
        var period = new DigestPeriodResolver.EffectivePeriod(
                OffsetDateTime.parse("2024-12-01T00:00:00Z"),
                OffsetDateTime.parse("2024-12-07T00:00:00Z"),
                true,
                true);
        llm.enqueueSuccess(
                "digest.item_enrich",
                objectMapper.readTree(
                        """
                        {"items":[
                          {"index":0,"summary":"Суть первая","recommendation":"Включить"},
                          {"index":1,"summary":"Суть вторая","recommendation":null}
                        ]}"""));
        var result = enricher.enrich(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), period, batch);
        assertThat(result).hasSize(2);
        assertThat(result.get(0).summary()).isEqualTo("Суть первая");
        assertThat(result.get(0).recommendation()).isEqualTo("Включить");
        assertThat(result.get(1).recommendation()).isNull();
    }

    @Test
    void fallsBackOnLlmFailure() throws Exception {
        var batch = List.of(item(0));
        var period = new DigestPeriodResolver.EffectivePeriod(
                OffsetDateTime.now().minusDays(7),
                OffsetDateTime.now(),
                false,
                false);
        llm.enqueueFailure("digest.item_enrich", new LlmException("invalidOutput", "bad json"));
        var result = enricher.enrich(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), period, batch);
        assertThat(result.getFirst().summary()).contains("Snippet");
        assertThat(result.getFirst().recommendation()).isNull();
    }

    @Test
    void skipsRemainingBatchesAfterNoConnection() throws Exception {
        var batch = List.of(item(0), item(1), item(2));
        var period = new DigestPeriodResolver.EffectivePeriod(
                OffsetDateTime.now().minusDays(1), OffsetDateTime.now(), false, false);
        llm.enqueueFailure(
                "digest.item_enrich",
                new LlmException("connectionNotConfigured", "none"));
        // second batch would be index 3+ but with 3 items one batch - test batching with 12 items
        var many = java.util.stream.IntStream.range(0, 12)
                .mapToObj(this::item)
                .toList();
        llm.enqueueFailure(
                "digest.item_enrich",
                new LlmException("connectionNotConfigured", "none"));
        var result = enricher.enrich(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), period, many);
        assertThat(result).hasSize(12);
        assertThat(llm.recordedCalls()).hasSize(1);
    }

    private CollectedFeedItem item(int index) {
        return new CollectedFeedItem(
                UUID.randomUUID(),
                "Source",
                "Title " + index,
                "https://example.com/" + index,
                null,
                "Snippet " + index);
    }
}