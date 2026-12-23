// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.process;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.DetachEvent;
import com.vaadin.flow.component.html.Div;

import java.util.concurrent.CompletableFuture;

/**
 * Vaadin host for the Flowable BPMN editor. JavaScript lifecycle is driven via
 * {@code window.EditlabBpmnEditor} (loaded by {@link BpmnEditorFrontend}).
 */
public class FlowableBpmnEditorComponent extends Div {

    private final Div canvas;
    private final Div properties;
    private String pendingXml;

    public FlowableBpmnEditorComponent() {
        addClassName("editlab-bpmn-editor-host");
        setSizeFull();

        canvas = new Div();
        canvas.addClassName("editlab-bpmn-editor__canvas");
        canvas.setSizeFull();

        properties = new Div();
        properties.addClassName("editlab-bpmn-editor__properties");

        add(canvas, properties);
    }

    /**
     * Loads or queues BPMN XML for the editor. Safe to call before attach.
     */
    public void setXml(String xml) {
        this.pendingXml = xml;
        if (xml != null) {
            getElement().executeJs("window.EditlabBpmnEditor.setXml($0, $1)", getElement(), xml);
        }
    }

    /**
     * Returns the current diagram XML from the client, or {@code null} if the editor is not initialised.
     */
    public CompletableFuture<String> requestXml() {
        return getElement()
                .executeJs("return window.EditlabBpmnEditor.exportXml($0)", getElement())
                .toCompletableFuture(String.class);
    }

    @Override
    protected void onAttach(AttachEvent attachEvent) {
        super.onAttach(attachEvent);
        getElement().executeJs(
                "window.EditlabBpmnEditor.init($0, $1, $2, $3)",
                getElement(),
                canvas.getElement(),
                properties.getElement(),
                pendingXml);
    }

    @Override
    protected void onDetach(DetachEvent detachEvent) {
        getElement().executeJs("window.EditlabBpmnEditor.destroy($0)", getElement());
        super.onDetach(detachEvent);
    }
}
