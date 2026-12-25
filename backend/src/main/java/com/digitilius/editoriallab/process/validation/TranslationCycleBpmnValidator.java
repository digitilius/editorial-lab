// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.validation;

import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import javax.xml.parsers.ParserConfigurationException;
import javax.xml.xpath.XPath;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

@Component
public class TranslationCycleBpmnValidator {

    private final SecureBpmnXmlParser xmlParser;

    public TranslationCycleBpmnValidator(SecureBpmnXmlParser xmlParser) {
        this.xmlParser = xmlParser;
    }

    public BpmnValidationResult validate(String xml) {
        if (xml == null || xml.isBlank()) {
            return BpmnValidationResult.singleError(
                    BpmnValidationCodes.V1, "Некорректный XML: пустое содержимое");
        }
        if (BpmnContractValidationSupport.exceedsSize(xml)) {
            return BpmnValidationResult.singleError(
                    BpmnValidationCodes.SIZE, "Размер BPMN XML превышает допустимый лимит (1 МиБ)");
        }
        Document doc;
        try {
            doc = xmlParser.parse(xml.getBytes(StandardCharsets.UTF_8));
        } catch (ParserConfigurationException | IOException | SAXException e) {
            return BpmnValidationResult.singleError(
                    BpmnValidationCodes.V1, "Некорректный XML: файл не разбирается как BPMN 2.0");
        }

        BpmnValidationResult.Builder builder = BpmnValidationResult.builder();
        XPath xpath = BpmnContractValidationSupport.newXPath();
        BpmnContractValidationSupport.validateSingleExecutableProcess(
                doc, xpath, TranslationCycleBpmnContract.PROCESS_KEY, builder);
        BpmnContractValidationSupport.validateFlowNodes(doc, TranslationCycleBpmnContract.FLOW_NODES, builder);
        BpmnContractValidationSupport.validateListedExternalWorkers(
                doc, TranslationCycleBpmnContract.EXTERNAL_WORKER_TOPICS, builder);
        BpmnContractValidationSupport.validateMessagePresent(
                doc, TranslationCycleBpmnContract.MESSAGE_RUNS_FINISHED, builder);
        validateNoWave2(doc, builder);
        BpmnContractValidationSupport.validateNoDelegateExpression(doc, builder);
        BpmnContractValidationSupport.validateForbiddenFragments(xml, builder);
        return builder.build();
    }

    private static void validateNoWave2(Document doc, BpmnValidationResult.Builder builder) {
        for (String forbiddenId : TranslationCycleBpmnContract.FORBIDDEN_ELEMENT_IDS) {
            NodeList all = doc.getElementsByTagNameNS(ArticleCycleBpmnContract.MODEL_NS, "*");
            for (int i = 0; i < all.getLength(); i++) {
                if (forbiddenId.equals(((org.w3c.dom.Element) all.item(i)).getAttribute("id"))) {
                    builder.addError(
                            BpmnValidationIssue.error(
                                    BpmnValidationCodes.V3,
                                    "Элемент «" + forbiddenId + "» недопустим в translationCycle",
                                    forbiddenId));
                }
            }
        }
    }
}