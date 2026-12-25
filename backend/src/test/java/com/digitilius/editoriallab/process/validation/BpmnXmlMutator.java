// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.validation;

import com.digitilius.editoriallab.process.ArticleCycleProcess;

/**
 * String-based BPMN mutations for validator unit tests only (does not modify contract files).
 */
public final class BpmnXmlMutator {

    private BpmnXmlMutator() {
    }

    public static String replaceFirst(String xml, String target, String replacement) {
        int index = xml.indexOf(target);
        if (index < 0) {
            throw new IllegalArgumentException("Target not found: " + target);
        }
        return xml.substring(0, index) + replacement + xml.substring(index + target.length());
    }

    public static String removeUserTask(String xml, String taskId) {
        String open = "<userTask id=\"" + taskId + "\"";
        int start = xml.indexOf(open);
        if (start < 0) {
            throw new IllegalArgumentException("userTask not found: " + taskId);
        }
        int end = xml.indexOf("</userTask>", start);
        if (end < 0) {
            throw new IllegalArgumentException("userTask end not found: " + taskId);
        }
        return xml.substring(0, start) + xml.substring(end + "</userTask>".length());
    }

    public static String duplicateUserTaskOpening(String xml, String taskId) {
        String open = "<userTask id=\"" + taskId + "\"";
        int start = xml.indexOf(open);
        if (start < 0) {
            throw new IllegalArgumentException("userTask not found: " + taskId);
        }
        int end = xml.indexOf("</userTask>", start);
        if (end < 0) {
            throw new IllegalArgumentException("userTask end not found: " + taskId);
        }
        String fragment = xml.substring(start, end + "</userTask>".length());
        return xml.substring(0, end + "</userTask>".length()) + fragment + xml.substring(end + "</userTask>".length());
    }

    public static String addSecondExecutableProcess(String xml) {
        String insert =
                "<process id=\"extraExec\" name=\"Extra\" isExecutable=\"true\"><startEvent id=\"extraStart\"/></process>";
        int index = xml.indexOf("</definitions>");
        return xml.substring(0, index) + insert + xml.substring(index);
    }

    public static String wrongProcessId(String xml) {
        if (xml.contains("id=\"mvpArticleCycle\"")) {
            return replaceFirst(xml, "id=\"mvpArticleCycle\"", "id=\"wrongProcess\"");
        }
        if (xml.contains("id=\"digestCycle\"")) {
            return replaceFirst(xml, "id=\"digestCycle\"", "id=\"wrongProcess\"");
        }
        if (xml.contains("id=\"translationCycle\"")) {
            return replaceFirst(xml, "id=\"translationCycle\"", "id=\"wrongProcess\"");
        }
        if (xml.contains("id=\"glossaryTermApproval\"")) {
            return replaceFirst(xml, "id=\"glossaryTermApproval\"", "id=\"wrongProcess\"");
        }
        throw new IllegalArgumentException("No known process id found in XML");
    }

    public static String removeServiceTask(String xml, String taskId) {
        String open = "<serviceTask id=\"" + taskId + "\"";
        int start = xml.indexOf(open);
        if (start < 0) {
            throw new IllegalArgumentException("serviceTask not found: " + taskId);
        }
        int end = xml.indexOf("</serviceTask>", start);
        if (end < 0) {
            throw new IllegalArgumentException("serviceTask end not found: " + taskId);
        }
        return xml.substring(0, start) + xml.substring(end + "</serviceTask>".length());
    }

    public static String wrongWaveTopic(String xml) {
        return replaceFirst(
                xml,
                "id=\"stWave1\" name=\"Волна 1: поставить прогоны\" flowable:type=\"external-worker\" flowable:topic=\""
                        + ArticleCycleProcess.TOPIC_CHECKS_ENQUEUE
                        + "\"",
                "id=\"stWave1\" name=\"Волна 1: поставить прогоны\" flowable:type=\"external-worker\" flowable:topic=\"wrong.topic\"");
    }

    public static String addExtraExternalWorker(String xml) {
        String task =
                "<serviceTask id=\"stExtra\" flowable:type=\"external-worker\" flowable:topic=\"checks.unknown\"/>";
        return replaceFirst(xml, "<serviceTask id=\"stWave1\"", task + "<serviceTask id=\"stWave1\"");
    }

    public static String wrongReviewAssignee(String xml) {
        return replaceFirst(
                xml,
                "<userTask id=\"tReview\" name=\"Приёмка и разбор смысла\" flowable:candidateGroups=\"${officeId}:editor\"",
                "<userTask id=\"tReview\" name=\"Приёмка и разбор смысла\" flowable:assignee=\"${authorId}\"");
    }

    public static String addCandidateUsers(String xml, String taskId) {
        String marker = "<userTask id=\"" + taskId + "\"";
        return replaceFirst(xml, marker, marker + " flowable:candidateUsers=\"user1\"");
    }

    public static String addDelegateExpression(String xml) {
        return replaceFirst(xml, "<serviceTask id=\"stWave1\"", "<serviceTask id=\"stWave1\" delegateExpression=\"${x}\"");
    }

    public static String wrongCatchMessage(String xml) {
        return replaceFirst(xml, "id=\"msgRunsFinished\" name=\"runsFinished\"", "id=\"msgRunsFinished\" name=\"wrongMsg\"");
    }

    public static String attachBoundaryToWriter(String xml) {
        return replaceFirst(xml, "attachedToRef=\"tDraft\"", "attachedToRef=\"tWriter\"");
    }

    public static String wrongGatewayDefault(String xml) {
        return replaceFirst(xml, "default=\"fWriterNo\"", "default=\"fWriterYes\"");
    }

    public static String wrongWriterCondition(String xml) {
        return replaceFirst(
                xml,
                ">${execution.getVariable('writerMode') == 'true'}</conditionExpression>",
                ">${execution.getVariable('writerMode') == 'false'}</conditionExpression>");
    }

    public static String removeWaveTimeout(String xml) {
        return replaceFirst(xml, ">${waveTimeout}</timeDuration>", ">PT1M</timeDuration>");
    }

    public static String removeBpmnShape(String xml, String elementId) {
        String pattern = "<bpmndi:BPMNShape id=\"";
        int searchFrom = 0;
        while (true) {
            int start = xml.indexOf(pattern, searchFrom);
            if (start < 0) {
                throw new IllegalArgumentException("BPMNShape not found for: " + elementId);
            }
            int bpmnElement = xml.indexOf("bpmnElement=\"" + elementId + "\"", start);
            if (bpmnElement > start && bpmnElement < xml.indexOf('>', start)) {
                int end = xml.indexOf("</bpmndi:BPMNShape>", start);
                return xml.substring(0, start) + xml.substring(end + "</bpmndi:BPMNShape>".length());
            }
            searchFrom = start + pattern.length();
        }
    }

    public static String mismatchExecutorOnDraft(String xml) {
        String ns = ArticleCycleBpmnContract.EDITLAB_NS;
        return replaceFirst(
                xml,
                "<userTask id=\"tDraft\" name=\"Черновик и самопроверка\" flowable:assignee=\"${authorId}\">",
                "<userTask id=\"tDraft\" name=\"Черновик и самопроверка\" xmlns:editlab=\""
                        + ns
                        + "\" editlab:executor=\"writer\" flowable:assignee=\"${authorId}\">");
    }

    public static String unknownExecutor(String xml) {
        String ns = ArticleCycleBpmnContract.EDITLAB_NS;
        return replaceFirst(
                xml,
                "<userTask id=\"tDraft\" name=\"Черновик и самопроверка\" flowable:assignee=\"${authorId}\">",
                "<userTask id=\"tDraft\" name=\"Черновик и самопроверка\" xmlns:editlab=\""
                        + ns
                        + "\" editlab:executor=\"customRole\" flowable:assignee=\"${authorId}\">");
    }

    public static String oversized(String xml) {
        StringBuilder pad = new StringBuilder(xml);
        pad.append("<!--");
        pad.append("x".repeat(ArticleCycleBpmnContract.MAX_XML_UTF8_BYTES));
        pad.append("-->");
        return pad.toString();
    }
}
