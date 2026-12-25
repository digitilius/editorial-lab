// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.process;

import com.digitilius.editoriallab.process.ArticleCycleProcess;
import com.digitilius.editoriallab.process.validation.BpmnValidationCodes;
import com.digitilius.editoriallab.process.validation.BpmnValidationResult;
import com.digitilius.editoriallab.process.validation.ProcessBpmnValidatorRegistry;
import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.ClientCallable;
import com.vaadin.flow.component.DetachEvent;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import io.jmix.core.Messages;
import io.jmix.flowui.kit.component.button.JmixButton;
import java.util.concurrent.CompletableFuture;

/**
 * Vaadin host for the Flowable BPMN editor. JavaScript lifecycle is driven via
 * {@code window.EditlabBpmnEditor} (loaded by {@link BpmnEditorFrontend}).
 */
public class FlowableBpmnEditorComponent extends Div {

    public enum EditorChrome {
        STANDALONE,
        DEDICATED_SCREEN
    }

    private static final String MSG_GROUP = "com.digitilius.editoriallab.view.process";

    private static final String SVG_DOWNLOAD_NAME = "article-cycle.svg";

    private final Div canvas;
    private final Div properties;
    private final Div issuesPanel;
    private final ProcessBpmnValidatorRegistry bpmnValidatorRegistry;
    private String processKey = ArticleCycleProcess.PROCESS_KEY;
    private final JmixButton undoButton;
    private final JmixButton redoButton;
    private final Span dirtySpan;
    private final HorizontalLayout diagramToolbar;
    private final String cleanMessage;
    private final String dirtyMessage;
    private String pendingXml;
    private boolean dirty;
    private boolean propertiesPanelVisible = true;

    public FlowableBpmnEditorComponent(Messages messages, ProcessBpmnValidatorRegistry bpmnValidatorRegistry) {
        this(messages, bpmnValidatorRegistry, EditorChrome.STANDALONE);
    }

    public FlowableBpmnEditorComponent(
            Messages messages, ProcessBpmnValidatorRegistry bpmnValidatorRegistry, EditorChrome chrome) {
        this.bpmnValidatorRegistry = bpmnValidatorRegistry;
        addClassName("editlab-bpmn-editor");
        if (chrome == EditorChrome.DEDICATED_SCREEN) {
            addClassName("editlab-bpmn-editor--dedicated-screen");
        }
        setSizeFull();

        cleanMessage = messages.getMessage(MSG_GROUP, "bpmnEditor.clean");
        dirtyMessage = messages.getMessage(MSG_GROUP, "bpmnEditor.dirty");

        diagramToolbar = new HorizontalLayout();
        diagramToolbar.addClassName("editlab-bpmn-editor__toolbar");
        diagramToolbar.setWidthFull();
        diagramToolbar.setPadding(false);
        diagramToolbar.setSpacing(true);
        diagramToolbar.addClassName("editlab-bpmn-editor__toolbar--wrap");

        undoButton = toolbarButton(messages.getMessage(MSG_GROUP, "bpmnEditor.undo"));
        undoButton.setEnabled(false);
        undoButton.addClickListener(event -> runBridgeCommand("undo"));

        redoButton = toolbarButton(messages.getMessage(MSG_GROUP, "bpmnEditor.redo"));
        redoButton.setEnabled(false);
        redoButton.addClickListener(event -> runBridgeCommand("redo"));

        JmixButton zoomInButton = toolbarButton(messages.getMessage(MSG_GROUP, "bpmnEditor.zoomIn"));
        zoomInButton.addClickListener(event -> runBridgeCommand("zoomIn"));

        JmixButton zoomOutButton = toolbarButton(messages.getMessage(MSG_GROUP, "bpmnEditor.zoomOut"));
        zoomOutButton.addClickListener(event -> runBridgeCommand("zoomOut"));

        JmixButton fitButton = toolbarButton(messages.getMessage(MSG_GROUP, "bpmnEditor.fitToView"));
        fitButton.addClickListener(event -> runBridgeCommand("fitToView"));

        JmixButton exportXmlButton = toolbarButton(messages.getMessage(MSG_GROUP, "bpmnEditor.exportXml"));
        exportXmlButton.addClickListener(event -> getElement().executeJs(
                "window.EditlabBpmnEditor.downloadXml($0, $1)",
                getElement(),
                ArticleCycleProcess.RESOURCE_NAME));

        JmixButton exportSvgButton = toolbarButton(messages.getMessage(MSG_GROUP, "bpmnEditor.exportSvg"));
        exportSvgButton.addClickListener(event -> getElement().executeJs(
                "window.EditlabBpmnEditor.downloadSvg($0, $1)",
                getElement(),
                SVG_DOWNLOAD_NAME));

        dirtySpan = new Span(cleanMessage);
        dirtySpan.addClassName("editlab-bpmn-editor__dirty");

        diagramToolbar.add(
                undoButton,
                redoButton,
                zoomInButton,
                zoomOutButton,
                fitButton);
        if (chrome == EditorChrome.STANDALONE) {
            JmixButton validateButton = toolbarButton(messages.getMessage(MSG_GROUP, "bpmnEditor.validate"));
            validateButton.addClickListener(
                    event -> getElement().executeJs("window.EditlabBpmnEditor.validate($0)", getElement()));
            diagramToolbar.add(validateButton);
        }
        diagramToolbar.add(exportXmlButton, exportSvgButton, dirtySpan);
        diagramToolbar.expand(dirtySpan);

        canvas = new Div();
        canvas.addClassName("editlab-bpmn-editor__canvas");
        canvas.setSizeFull();

        properties = new Div();
        properties.addClassName("editlab-bpmn-editor__properties");

        Div editorHost = new Div();
        editorHost.addClassName("editlab-bpmn-editor-host");
        editorHost.setWidthFull();
        editorHost.add(canvas, properties);

        issuesPanel = new Div();
        issuesPanel.addClassName("editlab-bpmn-editor__issues");

        VerticalLayout body = new VerticalLayout(editorHost, issuesPanel);
        body.addClassName("editlab-bpmn-editor__body");
        body.setPadding(false);
        body.setSpacing(false);
        body.setSizeFull();
        body.setFlexGrow(1, editorHost);
        editorHost.setSizeFull();

        if (chrome == EditorChrome.STANDALONE) {
            add(diagramToolbar, body);
        } else {
            add(body);
        }
    }

    /**
     * Diagram controls (undo, zoom, export, dirty indicator) for embedding in a view toolbar on dedicated screens.
     */
    public HorizontalLayout getDiagramToolbar() {
        return diagramToolbar;
    }

    public void setPropertiesPanelVisible(boolean visible) {
        propertiesPanelVisible = visible;
        properties.getElement().getClassList().set("editlab-bpmn-editor__properties--hidden", !visible);
        getElement().executeJs(
                "requestAnimationFrame(() => window.EditlabBpmnEditor.resize($0))", getElement());
    }

    public boolean isPropertiesPanelVisible() {
        return propertiesPanelVisible;
    }

    private void runBridgeCommand(String command) {
        getElement().executeJs("window.EditlabBpmnEditor." + command + "($0)", getElement());
    }

    private static JmixButton toolbarButton(String label) {
        JmixButton button = new JmixButton();
        button.setText(label);
        button.addThemeVariants(ButtonVariant.LUMO_SMALL);
        return button;
    }

    /**
     * Loads or queues BPMN XML for the editor. Safe to call before attach.
     */
    public void setProcessKey(String processKey) {
        this.processKey = processKey != null && !processKey.isBlank()
                ? processKey
                : ArticleCycleProcess.PROCESS_KEY;
    }

    public void setXml(String xml) {
        this.pendingXml = xml;
        dirty = false;
        dirtySpan.setText(cleanMessage);
        dirtySpan.getElement().getClassList().remove("editlab-bpmn-editor__dirty--active");
        if (xml != null) {
            getElement().executeJs("window.EditlabBpmnEditor.setXml($0, $1)", getElement(), xml);
        }
    }

    public boolean isDirty() {
        return dirty;
    }

    public void runValidation() {
        getElement().executeJs("window.EditlabBpmnEditor.validate($0)", getElement());
    }

    /**
     * Returns the current diagram XML from the client, or {@code null} if the editor is not initialised.
     */
    public CompletableFuture<String> requestXml() {
        return getElement()
                .executeJs("return window.EditlabBpmnEditor.exportXml($0)", getElement())
                .toCompletableFuture(String.class);
    }

    @ClientCallable
    public String validateBpmn(String xml) {
        if (xml == null || xml.isBlank()) {
            return BpmnValidationResult.singleError(
                            BpmnValidationCodes.V1, "Некорректный XML: пустое содержимое")
                    .toJson();
        }
        return bpmnValidatorRegistry.validate(processKey, xml).toJson();
    }

    @ClientCallable
    public void onEditorStateChanged(boolean canUndo, boolean canRedo, boolean dirty) {
        this.dirty = dirty;
        undoButton.setEnabled(canUndo);
        redoButton.setEnabled(canRedo);
        dirtySpan.setText(dirty ? dirtyMessage : cleanMessage);
        dirtySpan.getElement().getClassList().set("editlab-bpmn-editor__dirty--active", dirty);
    }

    @Override
    protected void onAttach(AttachEvent attachEvent) {
        super.onAttach(attachEvent);
        String uiLanguage = "ru";
        if (UI.getCurrent() != null && UI.getCurrent().getLocale() != null) {
            uiLanguage = UI.getCurrent().getLocale().getLanguage();
        }
        getElement().executeJs(
                "window.EditlabBpmnEditor.init($0, $1, $2, $3, $4, $5, $6)",
                getElement(),
                canvas.getElement(),
                properties.getElement(),
                pendingXml,
                BpmnExecutorOptions.toJson(),
                issuesPanel.getElement(),
                uiLanguage);
    }

    @Override
    protected void onDetach(DetachEvent detachEvent) {
        getElement().executeJs("window.EditlabBpmnEditor.destroy($0)", getElement());
        super.onDetach(detachEvent);
    }
}