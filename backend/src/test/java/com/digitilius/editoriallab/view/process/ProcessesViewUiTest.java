// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.process;

import com.digitilius.editoriallab.EditorialLabApplication;
import com.digitilius.editoriallab.entity.ProcessDefinition;
import com.digitilius.editoriallab.entity.ProcessVersion;
import com.digitilius.editoriallab.process.ArticleCycleProcess;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.flowui.ViewNavigators;
import io.jmix.flowui.component.grid.DataGrid;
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

import static org.assertj.core.api.Assertions.assertThat;

@UiTest
@SpringBootTest(classes = {EditorialLabApplication.class, FlowuiTestAssistConfiguration.class})
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class ProcessesViewUiTest {

    @Autowired
    ViewNavigators viewNavigators;

    @Test
    void opensProcessesViewWithSeededDefinitionVersionsAndActions() {
        View<?> origin = UiTestUtils.getCurrentView();
        viewNavigators.view(origin, ProcessesView.class).navigate();

        ProcessesView processesView = UiTestUtils.getCurrentView();

        DataGrid<ProcessDefinition> definitionsDataGrid =
                UiTestUtils.getComponent(processesView, "definitionsDataGrid");
        ProcessDefinition mvpDefinition = definitionsDataGrid.getItems().getItems().stream()
                .filter(d -> ArticleCycleProcess.PROCESS_KEY.equals(d.getKey()))
                .findFirst()
                .orElseThrow();
        definitionsDataGrid.select(mvpDefinition);

        DataGrid<ProcessVersion> versionsDataGrid = UiTestUtils.getComponent(processesView, "versionsDataGrid");
        assertThat(versionsDataGrid.getItems().getItems())
                .anyMatch(v -> Integer.valueOf(1).equals(v.getVersionNo()));

        assertActionPresent(processesView, "openInEditorButton", "openInEditorAction");
        assertActionPresent(processesView, "diffPreviousButton", "diffPreviousAction");
        assertActionPresent(processesView, "diffClasspathButton", "diffClasspathAction");
        assertActionPresent(processesView, "deployVersionButton", "deployVersionAction");
    }

    private static void assertActionPresent(ProcessesView view, String buttonId, String actionId) {
        JmixButton button = UiTestUtils.getComponent(view, buttonId);
        assertThat(button.getAction()).isNotNull();
        assertThat(button.getAction().getId()).isEqualTo(actionId);
    }
}