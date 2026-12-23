// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.checkrun;

import com.digitilius.editoriallab.EditorialLabApplication;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.entity.KeyValueEntity;
import io.jmix.flowui.ViewNavigators;
import io.jmix.flowui.component.grid.DataGrid;
import io.jmix.flowui.testassist.FlowuiTestAssistConfiguration;
import io.jmix.flowui.testassist.UiTest;
import io.jmix.flowui.testassist.UiTestUtils;
import io.jmix.flowui.view.View;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@UiTest
@SpringBootTest(classes = {EditorialLabApplication.class, FlowuiTestAssistConfiguration.class})
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class CheckRunListViewUiTest {

    @Autowired
    ViewNavigators viewNavigators;

    @Test
    void opensCheckRunListViewWithRunsQueueGridsAndActions() {
        View<?> origin = UiTestUtils.getCurrentView();
        viewNavigators.view(origin, CheckRunListView.class).navigate();

        CheckRunListView listView = UiTestUtils.getCurrentView();

        DataGrid<CheckRun> runsDataGrid = UiTestUtils.getComponent(listView, "runsDataGrid");
        DataGrid<KeyValueEntity> queueJobsDataGrid = UiTestUtils.getComponent(listView, "queueJobsDataGrid");

        Assertions.assertNotNull(runsDataGrid);
        Assertions.assertNotNull(queueJobsDataGrid);
        Assertions.assertNotNull(UiTestUtils.getComponent(listView, "retryRunButton"));
        Assertions.assertNotNull(UiTestUtils.getComponent(listView, "refreshRunsButton"));
        Assertions.assertNotNull(UiTestUtils.getComponent(listView, "retryQueueJobButton"));
        Assertions.assertNotNull(UiTestUtils.getComponent(listView, "refreshQueueButton"));
    }
}
