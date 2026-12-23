// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.process;

import com.digitilius.editoriallab.process.ArticleCycleProcess;
import com.digitilius.editoriallab.process.validation.ArticleCycleBpmnValidator;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.Route;
import io.jmix.core.Messages;
import io.jmix.flowui.view.StandardView;
import io.jmix.flowui.view.Subscribe;
import io.jmix.flowui.view.ViewComponent;
import io.jmix.flowui.view.ViewController;
import io.jmix.flowui.view.ViewDescriptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

@Route(value = "processes", layout = MainView.class)
@ViewController(id = "editlab_Processes")
@ViewDescriptor(path = "processes-view.xml")
public class ProcessesView extends StandardView {

    @Autowired
    private Messages messages;

    @Autowired
    private ArticleCycleBpmnValidator articleCycleBpmnValidator;

    @ViewComponent
    private VerticalLayout editorBox;

    @Subscribe
    public void onInit(final InitEvent event) {
        String bpmnXml;
        try {
            bpmnXml = new ClassPathResource(ArticleCycleProcess.RESOURCE)
                    .getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }

        FlowableBpmnEditorComponent editor =
                new FlowableBpmnEditorComponent(messages, articleCycleBpmnValidator);
        editor.setSizeFull();
        editor.setXml(bpmnXml);
        editorBox.add(editor);
    }
}