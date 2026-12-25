// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.validation;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import javax.xml.namespace.NamespaceContext;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathExpressionException;
import javax.xml.xpath.XPathFactory;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * Shared BPMN contract checks for track-9 process validators.
 */
final class BpmnContractValidationSupport {

    static final String EXTERNAL_WORKER_TYPE = "external-worker";

    private BpmnContractValidationSupport() {
    }

    static Document parseOrNull(SecureBpmnXmlParser parser, String xml) {
        if (xml == null || xml.isBlank()) {
            return null;
        }
        byte[] utf8 = xml.getBytes(StandardCharsets.UTF_8);
        if (utf8.length > ArticleCycleBpmnContract.MAX_XML_UTF8_BYTES) {
            return null;
        }
        try {
            return parser.parse(utf8);
        } catch (ParserConfigurationException | IOException | SAXException e) {
            return null;
        }
    }

    static boolean exceedsSize(String xml) {
        return xml != null && xml.getBytes(StandardCharsets.UTF_8).length > ArticleCycleBpmnContract.MAX_XML_UTF8_BYTES;
    }

    static void validateSingleExecutableProcess(
            Document doc, XPath xpath, String expectedProcessId, BpmnValidationResult.Builder builder) {
        try {
            NodeList executable =
                    (NodeList)
                            xpath.evaluate(
                                    "//*[local-name()='process' and @isExecutable='true']",
                                    doc,
                                    XPathConstants.NODESET);
            int matchCount = 0;
            for (int i = 0; i < executable.getLength(); i++) {
                Element process = (Element) executable.item(i);
                String id = process.getAttribute("id");
                if (expectedProcessId.equals(id)) {
                    matchCount++;
                } else {
                    builder.addError(
                            BpmnValidationIssue.error(
                                    BpmnValidationCodes.V2,
                                    "Другой исполняемый process с id «" + id + "» недопустим",
                                    id));
                }
            }
            if (matchCount != 1) {
                builder.addError(
                        BpmnValidationIssue.error(
                                BpmnValidationCodes.V2,
                                "Должен быть ровно один исполняемый process с id «"
                                        + expectedProcessId
                                        + "»"));
            }
        } catch (XPathExpressionException e) {
            throw new IllegalStateException("V2 XPath failed", e);
        }
    }

    static void validateFlowNodes(
            Document doc, Map<String, String> flowNodes, BpmnValidationResult.Builder builder) {
        for (var entry : flowNodes.entrySet()) {
            String id = entry.getKey();
            String expectedLocalName = entry.getValue();
            int count = countModelElementsById(doc, id);
            if (count == 0) {
                builder.addError(
                        BpmnValidationIssue.error(
                                BpmnValidationCodes.V3, "Элемент " + id + " отсутствует", id));
                continue;
            }
            if (count > 1) {
                builder.addError(
                        BpmnValidationIssue.error(
                                BpmnValidationCodes.V3,
                                "Элемент с id «" + id + "» встречается более одного раза",
                                id));
                continue;
            }
            Element element = findAnyModelElementById(doc, id);
            if (element != null && !expectedLocalName.equals(element.getLocalName())) {
                builder.addError(
                        BpmnValidationIssue.error(
                                BpmnValidationCodes.V3,
                                "Элемент «"
                                        + id
                                        + "» имеет неверный тип «"
                                        + element.getLocalName()
                                        + "», ожидается «"
                                        + expectedLocalName
                                        + "»",
                                id));
            }
        }
    }

    static void validateListedExternalWorkers(
            Document doc, Map<String, String> externalWorkerTopics, BpmnValidationResult.Builder builder) {
        for (var entry : externalWorkerTopics.entrySet()) {
            String taskId = entry.getKey();
            String expectedTopic = entry.getValue();
            Element task = findSingleModelElement(doc, "serviceTask", taskId);
            if (task == null) {
                continue;
            }
            assertExternalWorker(task, taskId, expectedTopic, builder);
        }
        NodeList serviceTasks = doc.getElementsByTagNameNS(ArticleCycleBpmnContract.MODEL_NS, "serviceTask");
        for (int i = 0; i < serviceTasks.getLength(); i++) {
            Element task = (Element) serviceTasks.item(i);
            String id = task.getAttribute("id");
            String type = task.getAttributeNS(ArticleCycleBpmnContract.FLOWABLE_NS, "type");
            if (!EXTERNAL_WORKER_TYPE.equals(type)) {
                continue;
            }
            if (!externalWorkerTopics.containsKey(id)) {
                builder.addError(
                        BpmnValidationIssue.error(
                                BpmnValidationCodes.V4,
                                "Service task «"
                                        + id
                                        + "» не должен использовать external-worker",
                                id));
            }
        }
    }

    static void validateAllExternalWorkersHaveTopic(Document doc, BpmnValidationResult.Builder builder) {
        NodeList serviceTasks = doc.getElementsByTagNameNS(ArticleCycleBpmnContract.MODEL_NS, "serviceTask");
        for (int i = 0; i < serviceTasks.getLength(); i++) {
            Element task = (Element) serviceTasks.item(i);
            String type = task.getAttributeNS(ArticleCycleBpmnContract.FLOWABLE_NS, "type");
            if (!EXTERNAL_WORKER_TYPE.equals(type)) {
                continue;
            }
            String id = task.getAttribute("id");
            String topic = task.getAttributeNS(ArticleCycleBpmnContract.FLOWABLE_NS, "topic");
            if (topic == null || topic.isBlank()) {
                builder.addError(
                        BpmnValidationIssue.error(
                                BpmnValidationCodes.V4,
                                "Service task «" + id + "»: укажите flowable:topic",
                                id));
            }
        }
    }

    static void validateNoDelegateExpression(Document doc, BpmnValidationResult.Builder builder) {
        NodeList all = doc.getElementsByTagNameNS(ArticleCycleBpmnContract.MODEL_NS, "*");
        for (int i = 0; i < all.getLength(); i++) {
            if (!(all.item(i) instanceof Element element)) {
                continue;
            }
            scanAttributesForDelegate(element, builder);
        }
    }

    static void validateForbiddenFragments(String xml, BpmnValidationResult.Builder builder) {
        for (String fragment : ArticleCycleBpmnContract.FORBIDDEN_NAME_OR_VALUE_FRAGMENTS) {
            if (xml.contains(fragment)) {
                builder.addError(
                        BpmnValidationIssue.error(
                                BpmnValidationCodes.V6,
                                "Запрещённая конструкция в BPMN: " + fragment));
            }
        }
    }

    static void validateMessagePresent(Document doc, String messageName, BpmnValidationResult.Builder builder) {
        NodeList messages = doc.getElementsByTagNameNS(ArticleCycleBpmnContract.MODEL_NS, "message");
        for (int i = 0; i < messages.getLength(); i++) {
            Element message = (Element) messages.item(i);
            if (messageName.equals(message.getAttribute("name"))
                    || messageName.equals(message.getAttribute("id"))) {
                return;
            }
        }
        builder.addError(
                BpmnValidationIssue.error(
                        BpmnValidationCodes.V7,
                        "Сообщение «" + messageName + "» не объявлено"));
    }

    static XPath newXPath() {
        XPathFactory factory = XPathFactory.newInstance();
        XPath xpath = factory.newXPath();
        xpath.setNamespaceContext(
                new NamespaceContext() {
                    @Override
                    public String getNamespaceURI(String prefix) {
                        return switch (prefix) {
                            case "bpmn" -> ArticleCycleBpmnContract.MODEL_NS;
                            case "flowable" -> ArticleCycleBpmnContract.FLOWABLE_NS;
                            default -> null;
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

    private static void assertExternalWorker(
            Element task, String id, String expectedTopic, BpmnValidationResult.Builder builder) {
        String type = task.getAttributeNS(ArticleCycleBpmnContract.FLOWABLE_NS, "type");
        String topic = task.getAttributeNS(ArticleCycleBpmnContract.FLOWABLE_NS, "topic");
        if (!EXTERNAL_WORKER_TYPE.equals(type)) {
            builder.addError(
                    BpmnValidationIssue.error(
                            BpmnValidationCodes.V4,
                            "Service task «" + id + "» должен иметь flowable:type=\"external-worker\"",
                            id));
        }
        if (!expectedTopic.equals(topic)) {
            builder.addError(
                    BpmnValidationIssue.error(
                            BpmnValidationCodes.V4,
                            "Service task «"
                                    + id
                                    + "»: неверный topic «"
                                    + topic
                                    + "», ожидается «"
                                    + expectedTopic
                                    + "»",
                            id));
        }
    }

    private static void scanAttributesForDelegate(Element element, BpmnValidationResult.Builder builder) {
        String id = element.getAttribute("id");
        if (element.hasAttributes()) {
            for (int i = 0; i < element.getAttributes().getLength(); i++) {
                Node attr = element.getAttributes().item(i);
                if ("delegateExpression".equals(attr.getLocalName())) {
                    builder.addError(
                            BpmnValidationIssue.error(
                                    BpmnValidationCodes.V6,
                                    "Запрещённый атрибут delegateExpression",
                                    id));
                }
            }
        }
        NodeList children = element.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i) instanceof Element child) {
                scanAttributesForDelegate(child, builder);
            }
        }
    }

    private static int countModelElementsById(Document doc, String id) {
        NodeList all = doc.getElementsByTagNameNS(ArticleCycleBpmnContract.MODEL_NS, "*");
        int count = 0;
        for (int i = 0; i < all.getLength(); i++) {
            Element el = (Element) all.item(i);
            if (id.equals(el.getAttribute("id"))) {
                count++;
            }
        }
        return count;
    }

    private static Element findAnyModelElementById(Document doc, String id) {
        NodeList all = doc.getElementsByTagNameNS(ArticleCycleBpmnContract.MODEL_NS, "*");
        for (int i = 0; i < all.getLength(); i++) {
            Element el = (Element) all.item(i);
            if (id.equals(el.getAttribute("id"))) {
                return el;
            }
        }
        return null;
    }

    private static Element findSingleModelElement(Document doc, String localName, String id) {
        NodeList nodes = doc.getElementsByTagNameNS(ArticleCycleBpmnContract.MODEL_NS, localName);
        for (int i = 0; i < nodes.getLength(); i++) {
            Element el = (Element) nodes.item(i);
            if (id.equals(el.getAttribute("id"))) {
                return el;
            }
        }
        return null;
    }
}