// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.process;

import org.junit.jupiter.api.Test;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class BpmnExecutorOptionsTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @Test
    void listOptionsMatchesStaticCatalog() {
        List<BpmnExecutorOptions.ExecutorOption> options = BpmnExecutorOptions.listOptions();
        assertThat(options).hasSize(4);
        assertThat(options.get(0).value()).isEmpty();
        assertThat(options.get(0).label()).isEqualTo("— не задано —");
        assertThat(options.get(1).value()).isEqualTo(BpmnExecutorOptions.AUTHOR);
        assertThat(options.get(1).label()).isEqualTo("Автор (${authorId})");
        assertThat(options.get(2).value()).isEqualTo(BpmnExecutorOptions.WRITER);
        assertThat(options.get(2).label()).isEqualTo("Агент-писатель (${writerId})");
        assertThat(options.get(3).value()).isEqualTo(BpmnExecutorOptions.OFFICE_EDITORS);
        assertThat(options.get(3).label()).isEqualTo("Редакторы редакции (${officeId}:editor)");
    }

    @Test
    void toJsonRoundTripsWithStableOrdering() throws Exception {
        String json = BpmnExecutorOptions.toJson();
        List<BpmnExecutorOptions.ExecutorOption> parsed = OBJECT_MAPPER.readValue(
                json, new TypeReference<>() {});
        assertThat(parsed).isEqualTo(BpmnExecutorOptions.listOptions());
    }
}
