// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.config;

import com.digitilius.editoriallab.api.generated.model.ArticlePatch;
import org.junit.jupiter.api.Test;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class JsonNullableArticlePatchDeserializationTest {

    @Autowired
    ObjectMapper objectMapper;

    @Test
    void deadlineNullDeserializesAsPresentNull() throws Exception {
        ArticlePatch patch = objectMapper.readValue("{\"deadline\":null}", ArticlePatch.class);
        assertThat(patch.getDeadline()).isEqualTo(JsonNullable.of(null));
    }

    @Test
    void absentDeadlineStaysUndefined() throws Exception {
        ArticlePatch patch = objectMapper.readValue("{}", ArticlePatch.class);
        assertThat(patch.getDeadline()).isEqualTo(JsonNullable.undefined());
    }
}