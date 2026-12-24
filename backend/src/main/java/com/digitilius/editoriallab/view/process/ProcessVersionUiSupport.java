// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.process;

import com.digitilius.editoriallab.service.ProcessVersionDeployException;
import com.digitilius.editoriallab.service.ProcessVersionDeployResult;
import com.digitilius.editoriallab.service.ProcessVersionException;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.textfield.TextArea;
import io.jmix.flowui.Dialogs;
import io.jmix.flowui.view.MessageBundle;

/**
 * Shared dialogs and error text for process version list and BPMN editor views.
 */
public final class ProcessVersionUiSupport {

    private ProcessVersionUiSupport() {}

    public static String resolveErrorMessage(ProcessVersionException exception, MessageBundle messageBundle) {
        return switch (exception.getCode()) {
            case BLANK_XML -> messageBundle.getMessage("saveFailed.blankXml");
            case CONCURRENT_VERSION -> messageBundle.getMessage("saveFailed.concurrentVersion");
            case DEFINITION_NOT_FOUND -> messageBundle.getMessage("saveFailed.definitionNotFound");
            case VERSION_NOT_FOUND -> messageBundle.getMessage("saveFailed.versionNotFound");
        };
    }

    public static String resolveDeployErrorMessage(
            ProcessVersionDeployException exception, MessageBundle messageBundle) {
        return switch (exception.getCode()) {
            case ENGINE_DISABLED -> messageBundle.getMessage("deployFailed.engineDisabled");
            case ILLEGAL_STATUS -> messageBundle.getMessage("deployFailed.illegalStatus");
            case VALIDATION_ERRORS -> messageBundle.getMessage("deployFailed.validationErrors");
            case VERSION_NOT_FOUND -> messageBundle.getMessage("deployFailed.versionNotFound");
        };
    }

    public static void showDiffDialog(Dialogs dialogs, String title, String diffText) {
        TextArea diffArea = new TextArea();
        diffArea.setReadOnly(true);
        diffArea.setWidthFull();
        diffArea.setHeight("28em");
        diffArea.setValue(diffText);
        diffArea.addClassName("editlab-processes-view__diff");

        Div content = new Div(diffArea);
        content.setWidthFull();

        dialogs.createMessageDialog()
                .withHeader(title)
                .withContent(content)
                .withWidth("64em")
                .open();
    }

    public static void showDeployResultDialog(
            Dialogs dialogs, MessageBundle messageBundle, ProcessVersionDeployResult result, int versionNo) {
        StringBuilder body = new StringBuilder();
        if (result.noActiveOffices()) {
            body.append(messageBundle.getMessage("deployResult.noActiveOffices"));
        } else {
            for (ProcessVersionDeployResult.OfficeDeployOutcome office : result.offices()) {
                if (!body.isEmpty()) {
                    body.append('\n');
                }
                body.append(formatOfficeOutcomeLine(messageBundle, office));
            }
        }
        if (!body.isEmpty()) {
            body.append("\n\n");
        }
        if (result.dbUpdated()) {
            body.append(messageBundle.formatMessage("deployResult.summarySuccess", versionNo));
        } else if (result.offices().stream()
                .anyMatch(o -> o.outcome() == ProcessVersionDeployResult.OfficeDeployStatus.FAILED)) {
            body.append(messageBundle.formatMessage("deployResult.summaryPartial", versionNo));
        } else {
            body.append(messageBundle.formatMessage("deployResult.summaryFailed", versionNo));
        }

        TextArea resultArea = new TextArea();
        resultArea.setReadOnly(true);
        resultArea.setWidthFull();
        resultArea.setHeight("20em");
        resultArea.setValue(body.toString());
        resultArea.addClassName("editlab-processes-view__deploy-result");

        Div content = new Div(resultArea);
        content.setWidthFull();

        dialogs.createMessageDialog()
                .withHeader(messageBundle.getMessage("deployResult.title"))
                .withContent(content)
                .withWidth("48em")
                .open();
    }

    private static String formatOfficeOutcomeLine(
            MessageBundle messageBundle, ProcessVersionDeployResult.OfficeDeployOutcome office) {
        String name = office.officeName() != null ? office.officeName() : office.officeId().toString();
        return switch (office.outcome()) {
            case DEPLOYED -> messageBundle.formatMessage("deployResult.officeLine.deployed", name);
            case ALREADY_PRESENT -> messageBundle.formatMessage("deployResult.officeLine.alreadyPresent", name);
            case FAILED -> messageBundle.formatMessage(
                    "deployResult.officeLine.failed", name, office.message() != null ? office.message() : "");
        };
    }
}