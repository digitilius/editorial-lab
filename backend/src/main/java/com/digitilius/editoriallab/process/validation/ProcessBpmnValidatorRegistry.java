// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.validation;

import com.digitilius.editoriallab.process.ArticleCycleProcess;
import com.digitilius.editoriallab.process.DigestCycleProcess;
import com.digitilius.editoriallab.process.GlossaryTermApprovalProcess;
import com.digitilius.editoriallab.process.TranslationCycleProcess;
import org.springframework.stereotype.Component;

@Component
public class ProcessBpmnValidatorRegistry {

    private final ArticleCycleBpmnValidator articleCycleBpmnValidator;
    private final DigestCycleBpmnValidator digestCycleBpmnValidator;
    private final TranslationCycleBpmnValidator translationCycleBpmnValidator;
    private final GlossaryTermApprovalBpmnValidator glossaryTermApprovalBpmnValidator;
    private final GenericProcessBpmnValidator genericProcessBpmnValidator;

    public ProcessBpmnValidatorRegistry(
            ArticleCycleBpmnValidator articleCycleBpmnValidator,
            DigestCycleBpmnValidator digestCycleBpmnValidator,
            TranslationCycleBpmnValidator translationCycleBpmnValidator,
            GlossaryTermApprovalBpmnValidator glossaryTermApprovalBpmnValidator,
            GenericProcessBpmnValidator genericProcessBpmnValidator) {
        this.articleCycleBpmnValidator = articleCycleBpmnValidator;
        this.digestCycleBpmnValidator = digestCycleBpmnValidator;
        this.translationCycleBpmnValidator = translationCycleBpmnValidator;
        this.glossaryTermApprovalBpmnValidator = glossaryTermApprovalBpmnValidator;
        this.genericProcessBpmnValidator = genericProcessBpmnValidator;
    }

    public BpmnValidationResult validate(String processKey, String xml) {
        if (ArticleCycleProcess.PROCESS_KEY.equals(processKey)) {
            return articleCycleBpmnValidator.validate(xml);
        }
        if (DigestCycleProcess.PROCESS_KEY.equals(processKey)) {
            return digestCycleBpmnValidator.validate(xml);
        }
        if (TranslationCycleProcess.PROCESS_KEY.equals(processKey)) {
            return translationCycleBpmnValidator.validate(xml);
        }
        if (GlossaryTermApprovalProcess.PROCESS_KEY.equals(processKey)) {
            return glossaryTermApprovalBpmnValidator.validate(xml);
        }
        return genericProcessBpmnValidator.validate(processKey, xml);
    }
}