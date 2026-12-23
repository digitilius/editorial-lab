// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.validation;

import com.digitilius.editoriallab.process.ArticleCycleProcess;
import com.digitilius.editoriallab.view.process.BpmnExecutorOptions;
import org.springframework.stereotype.Component;
import org.w3c.dom.Attr;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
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
import java.util.Set;

/**
 * Server-side BPMN validation for the article-cycle process (Track 7.7). Normative rules follow
 * {@code docs/architecture/admin-ui.md} §«Серверная валидация BPMN».
 *
 * <p>Callers that persist a {@code ProcessVersion} set status and timestamps when saving; this component only
 * produces the JSON payload.
 */
@Component
public class ArticleCycleBpmnValidator {

    private static final String EXTERNAL_WORKER_TYPE = "external-worker";

    private final SecureBpmnXmlParser xmlParser;

    public ArticleCycleBpmnValidator(SecureBpmnXmlParser xmlParser) {
        this.xmlParser = xmlParser;
    }

    public BpmnValidationResult validate(String xml) {
        if (xml == null || xml.isBlank()) {
            return BpmnValidationResult.singleError(
                    BpmnValidationCodes.V1, "Некорректный XML: пустое содержимое");
        }
        byte[] utf8 = xml.getBytes(StandardCharsets.UTF_8);
        if (utf8.length > ArticleCycleBpmnContract.MAX_XML_UTF8_BYTES) {
            return BpmnValidationResult.singleError(
                    BpmnValidationCodes.SIZE, "Размер BPMN XML превышает допустимый лимит (1 МиБ)");
        }
        Document doc;
        try {
            doc = xmlParser.parse(utf8);
        } catch (ParserConfigurationException | IOException | SAXException e) {
            return BpmnValidationResult.singleError(
                    BpmnValidationCodes.V1, "Некорректный XML: файл не разбирается как BPMN 2.0");
        }

        BpmnValidationResult.Builder builder = BpmnValidationResult.builder();
        XPath xpath = newXPath();
        validateV2(doc, xpath, builder);
        validateV3(doc, builder);
        validateV4(doc, builder);
        validateV5(doc, builder);
        validateV6(doc, builder);
        validateV7(doc, xpath, builder);
        validateV8(doc, xpath, builder);
        validateV9(doc, xpath, builder);
        validateWarnings(doc, xpath, builder);
        return builder.build();
    }

    private static void validateV2(Document doc, XPath xpath, BpmnValidationResult.Builder builder) {
        try {
            NodeList executable =
                    (NodeList)
                            xpath.evaluate(
                                    "//*[local-name()='process' and @isExecutable='true']",
                                    doc,
                                    XPathConstants.NODESET);
            int mvpCount = 0;
            for (int i = 0; i < executable.getLength(); i++) {
                Element process = (Element) executable.item(i);
                String id = process.getAttribute("id");
                if (ArticleCycleBpmnContract.PROCESS_KEY.equals(id)) {
                    mvpCount++;
                } else {
                    builder.addError(
                            BpmnValidationIssue.error(
                                    BpmnValidationCodes.V2,
                                    "Другой исполняемый process с id «" + id + "» недопустим",
                                    id));
                }
            }
            if (mvpCount != 1) {
                builder.addError(
                        BpmnValidationIssue.error(
                                BpmnValidationCodes.V2,
                                "Должен быть ровно один исполняемый process с id «"
                                        + ArticleCycleBpmnContract.PROCESS_KEY
                                        + "»"));
            }
        } catch (XPathExpressionException e) {
            throw new IllegalStateException("V2 XPath failed", e);
        }
    }

    private static void validateV3(Document doc, BpmnValidationResult.Builder builder) {
        for (var entry : ArticleCycleBpmnContract.FLOW_NODES.entrySet()) {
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
            if (element == null) {
                continue;
            }
            if (!expectedLocalName.equals(element.getLocalName())) {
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

    private static void validateV4(Document doc, BpmnValidationResult.Builder builder) {
        for (var entry : ArticleCycleBpmnContract.EXTERNAL_WORKER_TOPICS.entrySet()) {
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
            // Contract tasks (type and topic) are checked by the loop above; here only unexpected external workers.
            if (!ArticleCycleBpmnContract.EXTERNAL_WORKER_TOPICS.containsKey(id)) {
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

    private static void validateV5(Document doc, BpmnValidationResult.Builder builder) {
        NodeList userTasks = doc.getElementsByTagNameNS(ArticleCycleBpmnContract.MODEL_NS, "userTask");
        for (int i = 0; i < userTasks.getLength(); i++) {
            Element task = (Element) userTasks.item(i);
            String id = task.getAttribute("id");
            String assignee = task.getAttributeNS(ArticleCycleBpmnContract.FLOWABLE_NS, "assignee");
            String candidateGroups =
                    task.getAttributeNS(ArticleCycleBpmnContract.FLOWABLE_NS, "candidateGroups");
            String candidateUsers =
                    task.getAttributeNS(ArticleCycleBpmnContract.FLOWABLE_NS, "candidateUsers");

            if (!candidateUsers.isEmpty()) {
                builder.addError(
                        BpmnValidationIssue.error(
                                BpmnValidationCodes.V5,
                                "User task «" + id + "»: flowable:candidateUsers недопустим",
                                id));
            }

            if (ArticleCycleProcess.TASK_WRITER.equals(id)) {
                if (!ArticleCycleBpmnContract.ASSIGNEE_WRITER.equals(assignee) || !candidateGroups.isEmpty()) {
                    builder.addError(
                            BpmnValidationIssue.error(
                                    BpmnValidationCodes.V5,
                                    "User task tWriter: требуется assignee «${writerId}» без candidateGroups",
                                    id));
                }
                continue;
            }
            if (ArticleCycleProcess.TASK_DRAFT.equals(id)) {
                if (!ArticleCycleBpmnContract.ASSIGNEE_AUTHOR.equals(assignee) || !candidateGroups.isEmpty()) {
                    builder.addError(
                            BpmnValidationIssue.error(
                                    BpmnValidationCodes.V5,
                                    "User task tDraft: требуется assignee «${authorId}» без candidateGroups",
                                    id));
                }
                continue;
            }
            if (Set.of(
                            ArticleCycleProcess.TASK_REVIEW,
                            ArticleCycleProcess.TASK_VERIFY,
                            ArticleCycleProcess.TASK_RELEASE)
                    .contains(id)) {
                if (!ArticleCycleBpmnContract.CANDIDATE_GROUPS_OFFICE.equals(candidateGroups)
                        || !assignee.isEmpty()) {
                    builder.addError(
                            BpmnValidationIssue.error(
                                    BpmnValidationCodes.V5,
                                    "User task «"
                                            + id
                                            + "»: требуется candidateGroups «${officeId}:editor» без assignee",
                                    id));
                }
                continue;
            }

            if (!isAllowedNonContractAssignment(assignee, candidateGroups)) {
                builder.addError(
                        BpmnValidationIssue.error(
                                BpmnValidationCodes.V5,
                                "User task «" + id + "»: недопустимое назначение исполнителя",
                                id));
            }
        }
    }

    private static boolean isAllowedNonContractAssignment(String assignee, String candidateGroups) {
        boolean hasAuthor =
                ArticleCycleBpmnContract.ASSIGNEE_AUTHOR.equals(assignee) && candidateGroups.isEmpty();
        boolean hasWriter =
                ArticleCycleBpmnContract.ASSIGNEE_WRITER.equals(assignee) && candidateGroups.isEmpty();
        boolean hasOffice =
                ArticleCycleBpmnContract.CANDIDATE_GROUPS_OFFICE.equals(candidateGroups)
                        && assignee.isEmpty();
        return hasAuthor || hasWriter || hasOffice;
    }

    private static void validateV6(Document doc, BpmnValidationResult.Builder builder) {
        traverseForV6(doc.getDocumentElement(), false, builder);
    }

    private static void traverseForV6(Element element, boolean insideDocumentation, BpmnValidationResult.Builder builder) {
        if (element == null) {
            return;
        }
        boolean inDoc = insideDocumentation || "documentation".equals(element.getLocalName());
        String ns = element.getNamespaceURI();
        boolean modelOrFlowable =
                ArticleCycleBpmnContract.MODEL_NS.equals(ns) || ArticleCycleBpmnContract.FLOWABLE_NS.equals(ns);

        if (modelOrFlowable && !inDoc) {
            if ("taskListener".equals(element.getLocalName())) {
                builder.addError(
                        BpmnValidationIssue.error(
                                BpmnValidationCodes.V6,
                                "Запрещённая конструкция taskListener",
                                nearestElementId(element)));
            }
            String localName = element.getLocalName();
            if (localName != null) {
                checkForbiddenFragment(builder, element, localName, "имя элемента");
            }
            checkAttributesV6(element, builder);
        }

        NodeList children = element.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child instanceof Element childEl) {
                traverseForV6(childEl, inDoc, builder);
            }
        }
    }

    private static void checkAttributesV6(Element element, BpmnValidationResult.Builder builder) {
        NamedNodeMap attrs = element.getAttributes();
        for (int i = 0; i < attrs.getLength(); i++) {
            Attr attr = (Attr) attrs.item(i);
            String name = attr.getLocalName() != null ? attr.getLocalName() : attr.getName();
            String value = attr.getValue();
            String attrNs = attr.getNamespaceURI();

            if ("delegateExpression".equals(name)) {
                reportV6(builder, element, "Запрещённый атрибут delegateExpression");
                continue;
            }
            if ("assigneeResolver".equals(name)) {
                reportV6(builder, element, "Запрещённый атрибут assigneeResolver");
                continue;
            }
            if ("class".equals(name) && ArticleCycleBpmnContract.FLOWABLE_NS.equals(attrNs)) {
                reportV6(builder, element, "Запрещённый атрибут flowable:class");
                continue;
            }
            if ("expression".equals(name) && ArticleCycleBpmnContract.FLOWABLE_NS.equals(attrNs)) {
                reportV6(builder, element, "Запрещённый атрибут flowable:expression");
                continue;
            }
            checkForbiddenFragment(builder, element, name, "имя атрибута");
            if (value != null && !value.isEmpty()) {
                checkForbiddenFragment(builder, element, value, "значение атрибута");
            }
        }
    }

    private static void checkForbiddenFragment(
            BpmnValidationResult.Builder builder, Element element, String text, String context) {
        for (String fragment : ArticleCycleBpmnContract.FORBIDDEN_NAME_OR_VALUE_FRAGMENTS) {
            if (text.contains(fragment)) {
                reportV6(
                        builder,
                        element,
                        "Запрещённая конструкция «"
                                + fragment
                                + "» в "
                                + context);
                return;
            }
        }
    }

    private static void reportV6(BpmnValidationResult.Builder builder, Element element, String message) {
        builder.addError(BpmnValidationIssue.error(BpmnValidationCodes.V6, message, nearestElementId(element)));
    }

    private static String nearestElementId(Element element) {
        Element current = element;
        while (current != null) {
            String id = current.getAttribute("id");
            if (id != null && !id.isEmpty()) {
                return id;
            }
            Node parent = current.getParentNode();
            current = parent instanceof Element parentEl ? parentEl : null;
        }
        return null;
    }

    private static void validateV7(Document doc, XPath xpath, BpmnValidationResult.Builder builder) {
        try {
            assertMessageCatch(xpath, doc, "catchRuns1", "intermediateCatchEvent", ArticleCycleProcess.MESSAGE_RUNS_FINISHED, builder);
            assertMessageCatch(
                    xpath,
                    doc,
                    "bRej",
                    "boundaryEvent",
                    ArticleCycleProcess.MESSAGE_REJECT_REQUESTED,
                    builder);

            Element boundary =
                    (Element)
                            xpath.evaluate(
                                    "//*[local-name()='boundaryEvent' and @id='bRej']",
                                    doc,
                                    XPathConstants.NODE);
            if (boundary != null) {
                String attached = boundary.getAttribute("attachedToRef");
                if (!ArticleCycleProcess.TASK_DRAFT.equals(attached)) {
                    builder.addError(
                            BpmnValidationIssue.error(
                                    BpmnValidationCodes.V7,
                                    "Граничное событие bRej должно быть прикреплено только к tDraft",
                                    "bRej"));
                }
            }
        } catch (XPathExpressionException e) {
            throw new IllegalStateException("V7 XPath failed", e);
        }
    }

    private static void assertMessageCatch(
            XPath xpath,
            Document doc,
            String eventId,
            String eventLocalName,
            String expectedMessageName,
            BpmnValidationResult.Builder builder)
            throws XPathExpressionException {
        String messageRef =
                xpath.evaluate(
                        "//*[local-name()='"
                                + eventLocalName
                                + "' and @id='"
                                + eventId
                                + "']"
                                + "//*[local-name()='messageEventDefinition']/@messageRef",
                        doc);
        if (messageRef == null || messageRef.isEmpty()) {
            builder.addError(
                    BpmnValidationIssue.error(
                            BpmnValidationCodes.V7,
                            "Событие «" + eventId + "» должно ожидать сообщение «" + expectedMessageName + "»",
                            eventId));
            return;
        }
        String actualName =
                xpath.evaluate(
                        "//*[local-name()='message' and @id='" + messageRef + "']/@name", doc);
        if (!expectedMessageName.equals(actualName)) {
            builder.addError(
                    BpmnValidationIssue.error(
                            BpmnValidationCodes.V7,
                            "Событие «"
                                    + eventId
                                    + "»: ожидается сообщение «"
                                    + expectedMessageName
                                    + "», фактически «"
                                    + actualName
                                    + "»",
                            eventId));
        }
    }

    private static void validateV8(Document doc, XPath xpath, BpmnValidationResult.Builder builder) {
        try {
            Element gwWriter = findSingleModelElement(doc, "exclusiveGateway", "gwWriter");
            if (gwWriter != null) {
                String defaultFlow = gwWriter.getAttribute("default");
                if (!"fWriterNo".equals(defaultFlow)) {
                    builder.addError(
                            BpmnValidationIssue.error(
                                    BpmnValidationCodes.V8,
                                    "Шлюз gwWriter: default должен быть fWriterNo",
                                    "gwWriter"));
                }
            }
            Element fWriterYes =
                    (Element)
                            xpath.evaluate(
                                    "//*[local-name()='sequenceFlow' and @id='fWriterYes']",
                                    doc,
                                    XPathConstants.NODE);
            if (fWriterYes == null) {
                builder.addError(
                        BpmnValidationIssue.error(
                                BpmnValidationCodes.V8,
                                "Поток fWriterYes отсутствует",
                                "fWriterYes"));
            } else {
                String condition =
                        xpath.evaluate(".//*[local-name()='conditionExpression']/text()", fWriterYes);
                if (condition == null
                        || !condition.contains("execution.getVariable('writerMode') == 'true'")) {
                    builder.addError(
                            BpmnValidationIssue.error(
                                    BpmnValidationCodes.V8,
                                    "Поток fWriterYes: условие должно содержать writerMode == 'true'",
                                    "fWriterYes"));
                }
            }
        } catch (XPathExpressionException e) {
            throw new IllegalStateException("V8 XPath failed", e);
        }
    }

    private static void validateV9(Document doc, XPath xpath, BpmnValidationResult.Builder builder) {
        try {
            String duration =
                    xpath.evaluate(
                            "//*[local-name()='intermediateCatchEvent' and @id='timer1']"
                                    + "//*[local-name()='timeDuration']/text()",
                            doc);
            if (duration == null || !duration.contains("${waveTimeout}")) {
                builder.addError(
                        BpmnValidationIssue.error(
                                BpmnValidationCodes.V9,
                                "Таймер timer1: длительность должна использовать ${waveTimeout}",
                                "timer1"));
            }
        } catch (XPathExpressionException e) {
            throw new IllegalStateException("V9 XPath failed", e);
        }
    }

    private static void validateWarnings(Document doc, XPath xpath, BpmnValidationResult.Builder builder) {
        try {
            for (String nodeId : ArticleCycleBpmnContract.FLOW_NODES.keySet()) {
                if (findAnyModelElementById(doc, nodeId) == null) {
                    continue;
                }
                Object shape =
                        xpath.evaluate(
                                "//bpmndi:BPMNShape[@bpmnElement='" + nodeId + "']",
                                doc,
                                XPathConstants.NODE);
                if (shape == null) {
                    builder.addWarning(
                            BpmnValidationIssue.warning(
                                    BpmnValidationCodes.DI_MISSING_SHAPE,
                                    "Отсутствует BPMN DI shape для элемента «" + nodeId + "»",
                                    nodeId));
                }
            }

            NodeList userTasks = doc.getElementsByTagNameNS(ArticleCycleBpmnContract.MODEL_NS, "userTask");
            for (int i = 0; i < userTasks.getLength(); i++) {
                Element task = (Element) userTasks.item(i);
                String id = task.getAttribute("id");
                String executor = readEditlabExecutor(task);
                String pool = task.getAttributeNS(ArticleCycleBpmnContract.EDITLAB_NS, "pool");

                if (pool != null && !pool.isEmpty()) {
                    builder.addWarning(
                            BpmnValidationIssue.warning(
                                    BpmnValidationCodes.EDITLAB_UNKNOWN_POOL,
                                    "Неизвестное значение editlab:pool на user task «" + id + "»",
                                    id));
                }

                if (executor.isEmpty()) {
                    continue;
                }
                if (!ArticleCycleBpmnContract.KNOWN_EXECUTOR_VALUES.contains(executor)) {
                    builder.addWarning(
                            BpmnValidationIssue.warning(
                                    BpmnValidationCodes.EDITLAB_UNKNOWN_EXECUTOR,
                                    "Неизвестное значение editlab:executor «" + executor + "»",
                                    id));
                    continue;
                }
                if (!executorConsistentWithFlowable(task, executor)) {
                    builder.addWarning(
                            BpmnValidationIssue.warning(
                                    BpmnValidationCodes.EDITLAB_EXECUTOR_MISMATCH,
                                    "editlab:executor не согласован с атрибутами Flowable на задаче «" + id + "»",
                                    id));
                }
            }
        } catch (XPathExpressionException e) {
            throw new IllegalStateException("Warning XPath failed", e);
        }
    }

    private static String readEditlabExecutor(Element task) {
        String prefixed = task.getAttributeNS(ArticleCycleBpmnContract.EDITLAB_NS, "executor");
        return prefixed != null ? prefixed : "";
    }

    private static boolean executorConsistentWithFlowable(Element task, String executor) {
        String assignee = task.getAttributeNS(ArticleCycleBpmnContract.FLOWABLE_NS, "assignee");
        String candidateGroups =
                task.getAttributeNS(ArticleCycleBpmnContract.FLOWABLE_NS, "candidateGroups");
        String candidateUsers =
                task.getAttributeNS(ArticleCycleBpmnContract.FLOWABLE_NS, "candidateUsers");

        if (!candidateUsers.isEmpty()) {
            return false;
        }

        return switch (executor) {
            case BpmnExecutorOptions.AUTHOR ->
                    ArticleCycleBpmnContract.ASSIGNEE_AUTHOR.equals(assignee) && candidateGroups.isEmpty();
            case BpmnExecutorOptions.WRITER ->
                    ArticleCycleBpmnContract.ASSIGNEE_WRITER.equals(assignee) && candidateGroups.isEmpty();
            case BpmnExecutorOptions.OFFICE_EDITORS ->
                    ArticleCycleBpmnContract.CANDIDATE_GROUPS_OFFICE.equals(candidateGroups)
                            && assignee.isEmpty();
            default -> true;
        };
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

    private static XPath newXPath() {
        XPath xpath = XPathFactory.newInstance().newXPath();
        xpath.setNamespaceContext(
                new NamespaceContext() {
                    @Override
                    public String getNamespaceURI(String prefix) {
                        return switch (prefix) {
                            case "bpmndi" -> ArticleCycleBpmnContract.DI_NS;
                            case "flowable" -> ArticleCycleBpmnContract.FLOWABLE_NS;
                            case "editlab" -> ArticleCycleBpmnContract.EDITLAB_NS;
                            default -> ArticleCycleBpmnContract.MODEL_NS;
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

    // TODO(7.9+): optional Flowable BPMN converter advisory when dependency is available
}
