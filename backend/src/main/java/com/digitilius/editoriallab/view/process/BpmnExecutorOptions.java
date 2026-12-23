// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.process;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

/**
 * Static executor catalog for the BPMN editor properties panel (Track 7.6). Labels match the
 * TypeScript fallback in {@code executorMapping.ts}.
 */
public final class BpmnExecutorOptions {

    public static final String AUTHOR = "author";
    public static final String WRITER = "writer";
    public static final String OFFICE_EDITORS = "officeEditors";

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private BpmnExecutorOptions() {}

    public record ExecutorOption(String value, String label) {}

    public static List<ExecutorOption> listOptions() {
        return List.of(
                new ExecutorOption("", "— не задано —"),
                new ExecutorOption(AUTHOR, "Автор (${authorId})"),
                new ExecutorOption(WRITER, "Агент-писатель (${writerId})"),
                new ExecutorOption(OFFICE_EDITORS, "Редакторы редакции (${officeId}:editor)"));
    }

    public static String toJson() {
        try {
            return OBJECT_MAPPER.writeValueAsString(listOptions());
        } catch (JacksonException e) {
            throw new IllegalStateException("Failed to serialize executor options", e);
        }
    }
}
