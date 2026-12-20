// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.llmtrace;

import com.digitilius.editoriallab.entity.LlmTrace;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.router.Route;
import io.jmix.flowui.view.EditedEntityContainer;
import io.jmix.flowui.view.StandardDetailView;
import io.jmix.flowui.view.ViewController;
import io.jmix.flowui.view.ViewDescriptor;

@Route(value = "llm-traces/:id", layout = MainView.class)
@ViewController(id = "editlab_LlmTrace.detail")
@ViewDescriptor(path = "llm-trace-detail-view.xml")
@EditedEntityContainer("traceDc")
public class LlmTraceDetailView extends StandardDetailView<LlmTrace> {
}