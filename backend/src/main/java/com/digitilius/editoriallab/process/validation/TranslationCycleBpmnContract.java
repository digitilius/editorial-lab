// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.validation;

import com.digitilius.editoriallab.process.TranslationCycleProcess;

import java.util.Map;
import java.util.Set;

public final class TranslationCycleBpmnContract {

    public static final String PROCESS_KEY = TranslationCycleProcess.PROCESS_KEY;
    public static final String MESSAGE_RUNS_FINISHED = "runsFinished";

    public static final Map<String, String> FLOW_NODES =
            Map.ofEntries(
                    Map.entry("start", "startEvent"),
                    Map.entry("stDraft", "serviceTask"),
                    Map.entry("stWave1", "serviceTask"),
                    Map.entry("evGw", "eventBasedGateway"),
                    Map.entry("catchRuns1", "intermediateCatchEvent"),
                    Map.entry("timer1", "intermediateCatchEvent"),
                    Map.entry("stExpire1", "serviceTask"),
                    Map.entry("tProofread", "userTask"),
                    Map.entry("gwProofread", "exclusiveGateway"),
                    Map.entry("stRevise", "serviceTask"),
                    Map.entry("tRelease", "userTask"),
                    Map.entry("gwRelease", "exclusiveGateway"),
                    Map.entry("stPublish", "serviceTask"),
                    Map.entry("stGlossary", "serviceTask"),
                    Map.entry("endPublished", "endEvent"));

    public static final Map<String, String> EXTERNAL_WORKER_TOPICS =
            Map.of(
                    "stDraft", "translation.draft",
                    "stWave1", "checks.enqueue",
                    "stExpire1", "checks.expire",
                    "stRevise", "translation.revise",
                    "stPublish", "publish.article",
                    "stGlossary", "glossary.apply");

    public static final Set<String> FORBIDDEN_ELEMENT_IDS = Set.of("stWave2");

    private TranslationCycleBpmnContract() {
    }
}