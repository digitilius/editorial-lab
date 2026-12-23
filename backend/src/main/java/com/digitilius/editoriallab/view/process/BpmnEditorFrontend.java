// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.process;

import com.vaadin.flow.component.dependency.JsModule;

/**
 * Loads the vendored Flowable BPMN editor frontend bundle for the admin Processes screen (Track 7).
 * <p>
 * Vaadin {@code executeJs} calls {@code window.EditlabBpmnEditor} ({@code init}, {@code setXml},
 * {@code exportXml}, {@code undo}, {@code redo}, {@code zoomIn}, {@code zoomOut}, {@code fitToView},
 * {@code downloadXml}, {@code downloadSvg}, {@code destroy}) from {@link FlowableBpmnEditorComponent}.
 */
@JsModule("./bpmn-editor/bpmn-editor.ts")
final class BpmnEditorFrontend {

    private BpmnEditorFrontend() {
    }
}