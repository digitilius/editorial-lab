// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.process;

import com.digitilius.editoriallab.EditorialLabApplication;
import com.digitilius.editoriallab.entity.ProcessVersion;
import com.digitilius.editoriallab.process.ArticleCycleProcess;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.RouteParam;
import com.vaadin.flow.router.RouteParameters;
import io.jmix.core.DataManager;
import io.jmix.flowui.ViewNavigators;
import io.jmix.flowui.kit.component.button.JmixButton;
import io.jmix.flowui.testassist.FlowuiTestAssistConfiguration;
import io.jmix.flowui.testassist.UiTest;
import io.jmix.flowui.testassist.UiTestUtils;
import io.jmix.flowui.view.View;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@UiTest
@SpringBootTest(classes = {EditorialLabApplication.class, FlowuiTestAssistConfiguration.class})
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class ProcessBpmnEditorViewUiTest {

    @Autowired
    ViewNavigators viewNavigators;

    @Autowired
    DataManager dataManager;

    @Test
    void opensEditorForSeededVersion() {
        ProcessVersion version = dataManager.load(ProcessVersion.class)
                .query("select v from editlab_ProcessVersion v where v.definition.key = :key and v.versionNo = 1")
                .parameter("key", ArticleCycleProcess.PROCESS_KEY)
                .one();

        View<?> origin = UiTestUtils.getCurrentView();
        viewNavigators.view(origin, ProcessBpmnEditorView.class)
                .withRouteParameters(new RouteParameters(
                        new RouteParam("versionId", version.getId().toString())))
                .navigate();

        ProcessBpmnEditorView editorView = UiTestUtils.getCurrentView();

        VerticalLayout editorBox = UiTestUtils.getComponent(editorView, "editorBox");
        assertThat(editorBox.getChildren())
                .anyMatch(child -> child instanceof FlowableBpmnEditorComponent);

        assertActionPresent(editorView, "backToListButton", "backToListAction");
        assertActionPresent(editorView, "saveDraftButton", "saveDraftAction");
        assertActionPresent(editorView, "validateButton", "validateAction");
        assertActionPresent(editorView, "deployVersionButton", "deployVersionAction");
    }

    @Test
    void invalidVersionIdReroutesToList() {
        View<?> origin = UiTestUtils.getCurrentView();
        viewNavigators.view(origin, ProcessBpmnEditorView.class)
                .withRouteParameters(new RouteParameters(
                        new RouteParam("versionId", UUID.randomUUID().toString())))
                .navigate();

        View<?> currentView = UiTestUtils.getCurrentView();
        assertThat(currentView).isInstanceOf(ProcessesView.class);
    }

    private static void assertActionPresent(ProcessBpmnEditorView view, String buttonId, String actionId) {
        JmixButton button = UiTestUtils.getComponent(view, buttonId);
        assertThat(button.getAction()).isNotNull();
        assertThat(button.getAction().getId()).isEqualTo(actionId);
    }
}