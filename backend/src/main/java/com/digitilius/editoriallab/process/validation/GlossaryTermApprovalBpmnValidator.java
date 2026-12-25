// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.validation;

import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.xml.sax.SAXException;

import javax.xml.parsers.ParserConfigurationException;
import javax.xml.xpath.XPath;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

@Component
public class GlossaryTermApprovalBpmnValidator {

    private final SecureBpmnXmlParser xmlParser;

    public GlossaryTermApprovalBpmnValidator(SecureBpmnXmlParser xmlParser) {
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
                doc, xpath, GlossaryTermApprovalBpmnContract.PROCESS_KEY, builder);
        BpmnContractValidationSupport.validateFlowNodes(
                doc, GlossaryTermApprovalBpmnContract.FLOW_NODES, builder);
        BpmnContractValidationSupport.validateListedExternalWorkers(
                doc, GlossaryTermApprovalBpmnContract.EXTERNAL_WORKER_TOPICS, builder);
        BpmnContractValidationSupport.validateNoDelegateExpression(doc, builder);
        BpmnContractValidationSupport.validateForbiddenFragments(xml, builder);
        return builder.build();
    }
}