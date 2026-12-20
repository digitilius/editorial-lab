// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.namespace.NamespaceContext;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Structural checks for Track 5 BPMN v2 ({@code docs/process/article-cycle.bpmn}).
 */
class ArticleCycleBpmnStructureTest {

    private static final String MODEL_NS = "http://www.omg.org/spec/BPMN/20100524/MODEL";
    private static final String FLOWABLE_NS = "http://flowable.org/bpmn";
    private static final String DI_NS = "http://www.omg.org/spec/BPMN/20100524/DI";

    private static final Map<String, String> FLOW_NODES =
            Map.ofEntries(
                    Map.entry("start", "startEvent"),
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

    private static final String[] FORBIDDEN_FRAGMENTS = {
        "delegateExpression",
        "taskListener",
        "gwWriter",
        "tWriter",
        "writerMode",
        "transitionAllowed",
        "articleStateDelegate",
        "transitionGuardDelegate",
        "assigneeResolver"
    };

    @Test
    void articleCycleBpmnMatchesTrack5Design() throws Exception {
        Path design = Path.of("..", "docs", "process", "article-cycle.bpmn");
        byte[] raw = Files.readAllBytes(design);
        // Documentation text may name the forbidden constructs ("no delegateExpression"); scan the model only.
        String xml = new String(raw, StandardCharsets.UTF_8).replaceAll("(?s)<documentation>.*?</documentation>", "");

        for (String fragment : FORBIDDEN_FRAGMENTS) {
            assertThat(xml).doesNotContain(fragment);
        }

        Document doc = parse(design);
        XPath xpath = newXPath(doc);

        assertThat(xpath.evaluate(
                        "//*[local-name()='process' and @id='mvpArticleCycle' and @isExecutable='true']",
                        doc,
                        XPathConstants.NODE))
                .isNotNull();

        for (var entry : FLOW_NODES.entrySet()) {
            String id = entry.getKey();
            String localName = entry.getValue();
            NodeList nodes =
                    (NodeList)
                            xpath.evaluate(
                                    "//*[local-name()='"
                                            + localName
                                            + "' and @id='"
                                            + id
                                            + "']",
                                    doc,
                                    XPathConstants.NODESET);
            assertThat(nodes.getLength()).as("element %s", id).isEqualTo(1);
            assertThat(xpath.evaluate(
                            "//bpmndi:BPMNShape[@bpmnElement='" + id + "']", doc, XPathConstants.NODE))
                    .isNotNull();
        }

        assertExternalWorker(doc, "stWave1", "checks.enqueue");
        assertExternalWorker(doc, "stWave2", "checks.enqueue");
        assertExternalWorker(doc, "stExpire1", "checks.expire");

        Element tDraft = elementById(doc, "userTask", "tDraft");
        assertThat(tDraft.getAttributeNS(FLOWABLE_NS, "assignee")).isEqualTo("${authorId}");
        for (String taskId : Set.of("tReview", "tVerify", "tRelease")) {
            Element task = elementById(doc, "userTask", taskId);
            assertThat(task.getAttributeNS(FLOWABLE_NS, "candidateGroups")).isEqualTo("${officeId}:editor");
        }

        assertThat(xpath.evaluate(
                        "//*[local-name()='intermediateCatchEvent' and @id='timer1']"
                                + "//*[local-name()='timeDuration']/text()",
                        doc))
                .contains("${waveTimeout}");

        assertMessageCatch(xpath, doc, "catchRuns1", "runsFinished");
        assertMessageCatch(xpath, doc, "bRej", "rejectRequested");

        Element boundary =
                (Element)
                        xpath.evaluate(
                                "//*[local-name()='boundaryEvent' and @id='bRej']",
                                doc,
                                XPathConstants.NODE);
        assertThat(boundary.getAttribute("attachedToRef")).isEqualTo("tDraft");
        assertThat(boundary.hasAttribute("cancelActivity")).isFalse();
        assertThat(boundary.getAttribute("cancelActivity")).isEmpty();
    }

    private static void assertExternalWorker(Document doc, String id, String topic) {
        Element task = elementById(doc, "serviceTask", id);
        assertThat(task.getAttributeNS(FLOWABLE_NS, "type")).isEqualTo("external-worker");
        assertThat(task.getAttributeNS(FLOWABLE_NS, "topic")).isEqualTo(topic);
    }

    private static Element elementById(Document doc, String localName, String id) {
        NodeList nodes = doc.getElementsByTagNameNS(MODEL_NS, localName);
        for (int i = 0; i < nodes.getLength(); i++) {
            Element el = (Element) nodes.item(i);
            if (id.equals(el.getAttribute("id"))) {
                return el;
            }
        }
        throw new AssertionError("No " + localName + " with id=" + id);
    }

    private static void assertMessageCatch(XPath xpath, Document doc, String eventId, String messageName)
            throws Exception {
        String messageRef =
                xpath.evaluate(
                        "//*[local-name()='"
                                + (eventId.equals("bRej") ? "boundaryEvent" : "intermediateCatchEvent")
                                + "' and @id='"
                                + eventId
                                + "']"
                                + "//*[local-name()='messageEventDefinition']/@messageRef",
                        doc);
        assertThat(messageRef).isNotEmpty();
        assertThat(xpath.evaluate(
                        "//*[local-name()='message' and @id='" + messageRef + "']/@name", doc))
                .isEqualTo(messageName);
    }

    private static Document parse(Path path) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(path.toFile());
    }

    private static XPath newXPath(Document doc) {
        XPath xpath = XPathFactory.newInstance().newXPath();
        xpath.setNamespaceContext(
                new NamespaceContext() {
                    @Override
                    public String getNamespaceURI(String prefix) {
                        return switch (prefix) {
                            case "bpmndi" -> DI_NS;
                            case "flowable" -> FLOWABLE_NS;
                            default -> MODEL_NS;
                        };
                    }

                    @Override
                    public String getPrefix(String namespaceURI) {
                        return null;
                    }

                    @Override
                    public Iterator<String> getPrefixes(String namespaceURI) {
                        return null;
                    }
                });
        return xpath;
    }
}