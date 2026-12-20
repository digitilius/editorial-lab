// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.prompt;

import com.digitilius.editoriallab.entity.Prompt;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.router.Route;
import io.jmix.flowui.view.DialogMode;
import io.jmix.flowui.view.LookupComponent;
import io.jmix.flowui.view.StandardListView;
import io.jmix.flowui.view.ViewController;
import io.jmix.flowui.view.ViewDescriptor;

@Route(value = "prompts", layout = MainView.class)
@ViewController(id = "editlab_Prompt.list")
@ViewDescriptor(path = "prompt-list-view.xml")
@LookupComponent("promptsDataGrid")
@DialogMode(width = "72em")
public class PromptListView extends StandardListView<Prompt> {
}