// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.llmtrace;

import com.digitilius.editoriallab.entity.LlmTrace;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.router.Route;
import io.jmix.flowui.view.DialogMode;
import io.jmix.flowui.view.LookupComponent;
import io.jmix.flowui.view.StandardListView;
import io.jmix.flowui.view.ViewController;
import io.jmix.flowui.view.ViewDescriptor;

@Route(value = "llm-traces", layout = MainView.class)
@ViewController(id = "editlab_LlmTrace.list")
@ViewDescriptor(path = "llm-trace-list-view.xml")
@LookupComponent("tracesDataGrid")
@DialogMode(width = "80em")
public class LlmTraceListView extends StandardListView<LlmTrace> {
}