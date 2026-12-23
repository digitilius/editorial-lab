// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.PromptVersion;
import com.digitilius.editoriallab.process.BpmnLineDiff;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.FetchPlans;
import org.springframework.stereotype.Service;

import java.util.Objects;
import java.util.UUID;

@Service("editlab_PromptVersionDiffService")
public class PromptVersionDiffService {

    private static final String METADATA_HEADER = "--- метаданные ---";
    private static final String NULL_MODEL = "—";
    private static final String PARAMS_CHANGED_LINE = "~параметры изменены";

    private final DataManager dataManager;
    private final FetchPlans fetchPlans;

    public PromptVersionDiffService(DataManager dataManager, FetchPlans fetchPlans) {
        this.dataManager = dataManager;
        this.fetchPlans = fetchPlans;
    }

    /** Loads both versions; orders by {@link PromptVersion#getNumber()} ascending for left/right. */
    public String diff(UUID firstId, UUID secondId) {
        PromptVersion first = load(firstId);
        PromptVersion second = load(secondId);
        if (!Objects.equals(first.getPrompt().getId(), second.getPrompt().getId())) {
            throw new IllegalArgumentException("Prompt versions belong to different prompts");
        }
        PromptVersion older;
        PromptVersion newer;
        if (first.getNumber() <= second.getNumber()) {
            older = first;
            newer = second;
        } else {
            older = second;
            newer = first;
        }
        return diffOrdered(older, newer);
    }

    /** {@code older} must have number less than or equal to {@code newer}. */
    public String diffOrdered(PromptVersion older, PromptVersion newer) {
        String metadata = metadataSection(older, newer);
        String textDiff = BpmnLineDiff.unified(older.getText(), newer.getText());
        if (metadata.isEmpty()) {
            return textDiff;
        }
        return metadata + "\n" + textDiff;
    }

    private String metadataSection(PromptVersion older, PromptVersion newer) {
        StringBuilder section = new StringBuilder();
        String oldModel = older.getModel();
        String newModel = newer.getModel();
        if (!Objects.equals(oldModel, newModel)) {
            appendMetadataLine(section, "-" + "модель: " + formatModel(oldModel));
            appendMetadataLine(section, "+" + "модель: " + formatModel(newModel));
        }
        String oldParams = normalizeParams(older.getParams());
        String newParams = normalizeParams(newer.getParams());
        if (!oldParams.equals(newParams)) {
            appendMetadataLine(section, PARAMS_CHANGED_LINE);
        }
        if (section.isEmpty()) {
            return "";
        }
        return METADATA_HEADER + "\n" + section;
    }

    private static void appendMetadataLine(StringBuilder section, String line) {
        if (!section.isEmpty()) {
            section.append('\n');
        }
        section.append(line);
    }

    private static String formatModel(String model) {
        return model == null ? NULL_MODEL : model;
    }

    private static String normalizeParams(String params) {
        if (params == null) {
            return "";
        }
        return params.replace("\r\n", "\n").replace('\r', '\n');
    }

    private PromptVersion load(UUID id) {
        FetchPlan fetchPlan = fetchPlans.builder(PromptVersion.class)
                .add("text")
                .add("model")
                .add("params")
                .add("number")
                .add("prompt", builder -> builder.add("id"))
                .build();
        return dataManager.load(PromptVersion.class)
                .id(id)
                .fetchPlan(fetchPlan)
                .optional()
                .orElseThrow(() -> new IllegalArgumentException("Prompt version not found: " + id));
    }
}
