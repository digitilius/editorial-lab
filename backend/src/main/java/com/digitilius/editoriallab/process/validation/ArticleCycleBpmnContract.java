// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.validation;

import com.digitilius.editoriallab.process.ArticleCycleProcess;
import com.digitilius.editoriallab.view.process.BpmnExecutorOptions;

import java.util.Map;
import java.util.Set;

/**
 * Article-cycle BPMN contract for server validation (Track 7.7). Duplicated from structural test constants
 * intentionally — do not refactor {@code ArticleCycleBpmnStructureTest} here.
 */
public final class ArticleCycleBpmnContract {

    public static final String MODEL_NS = "http://www.omg.org/spec/BPMN/20100524/MODEL";
    public static final String FLOWABLE_NS = "http://flowable.org/bpmn";
    public static final String DI_NS = "http://www.omg.org/spec/BPMN/20100524/DI";
    public static final String EDITLAB_NS = "https://digitilius.ru/editorial-lab/bpmn";

    public static final String PROCESS_KEY = ArticleCycleProcess.PROCESS_KEY;

    public static final String ASSIGNEE_AUTHOR = "${authorId}";
    public static final String ASSIGNEE_WRITER = "${writerId}";
    public static final String CANDIDATE_GROUPS_OFFICE = "${officeId}:editor";

    public static final int MAX_XML_UTF8_BYTES = 1_048_576;

    public static final Map<String, String> FLOW_NODES =
            Map.ofEntries(
                    Map.entry("start", "startEvent"),
                    Map.entry("gwWriter", "exclusiveGateway"),
                    Map.entry("tWriter", "userTask"),
                    Map.entry("tDraft", "userTask"),
                    Map.entry("bRej", "boundaryEvent"),
                    Map.entry("stWave1", "serviceTask"),
                    Map.entry("evGw", "eventBasedGateway"),
                    Map.entry("catchRuns1", "intermediateCatchEvent"),
                    Map.entry("timer1", "intermediateCatchEvent"),
                    Map.entry("stExpire1", "serviceTask"),
                    Map.entry("tReview", "userTask"),
                    Map.entry("gwReview", "exclusiveGateway"),
                    Map.entry("stWave2", "serviceTask"),
                    Map.entry("tVerify", "userTask"),
                    Map.entry("tRelease", "userTask"),
                    Map.entry("endPublished", "endEvent"),
                    Map.entry("endRejected", "endEvent"));

    public static final Map<String, String> EXTERNAL_WORKER_TOPICS =
            Map.of(
                    ArticleCycleProcess.ELEMENT_ST_WAVE1,
                    ArticleCycleProcess.TOPIC_CHECKS_ENQUEUE,
                    ArticleCycleProcess.ELEMENT_ST_WAVE2,
                    ArticleCycleProcess.TOPIC_CHECKS_ENQUEUE,
                    ArticleCycleProcess.ELEMENT_ST_EXPIRE1,
                    ArticleCycleProcess.TOPIC_CHECKS_EXPIRE);

    public static final Set<String> KNOWN_EXECUTOR_VALUES =
            Set.of("", BpmnExecutorOptions.AUTHOR, BpmnExecutorOptions.WRITER, BpmnExecutorOptions.OFFICE_EDITORS);

    public static final String[] FORBIDDEN_NAME_OR_VALUE_FRAGMENTS = {
        "transitionAllowed",
        "articleStateDelegate",
        "transitionGuardDelegate",
        "assigneeResolver"
    };

    private ArticleCycleBpmnContract() {
    }
}
