// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.process;

import com.vaadin.flow.component.dependency.JsModule;

/**
 * Loads the vendored Flowable BPMN editor frontend bundle for the admin Processes screen (Track 7).
 * Step 7.2 builds the Vaadin wrapper component on top of {@code window.EditlabBpmnEditor}.
 */
@JsModule("./bpmn-editor/bpmn-editor.ts")
final class BpmnEditorFrontend {

    private BpmnEditorFrontend() {
    }
}
