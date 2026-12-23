// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.usagerecord;

import com.digitilius.editoriallab.EditorialLabApplication;
import io.jmix.core.entity.KeyValueEntity;
import io.jmix.flowui.ViewNavigators;
import io.jmix.flowui.component.grid.DataGrid;
import io.jmix.flowui.testassist.FlowuiTestAssistConfiguration;
import io.jmix.flowui.testassist.UiTest;
import io.jmix.flowui.testassist.UiTestUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import com.digitilius.editoriallab.entity.UsageRecord;

@UiTest
@SpringBootTest(classes = {EditorialLabApplication.class, FlowuiTestAssistConfiguration.class})
@ActiveProfiles("test")
class UsageRecordListUiTest {

    @Autowired
    ViewNavigators viewNavigators;

    @Test
    void opensUsageRecordListViewWithRecordsAndTotalsGrids() {
        viewNavigators.view(UiTestUtils.getCurrentView(), UsageRecordListView.class).navigate();

        UsageRecordListView listView = UiTestUtils.getCurrentView();

        DataGrid<UsageRecord> recordsDataGrid = UiTestUtils.getComponent(listView, "recordsDataGrid");
        DataGrid<KeyValueEntity> monthlyTotalsDataGrid =
                UiTestUtils.getComponent(listView, "monthlyTotalsDataGrid");

        Assertions.assertNotNull(recordsDataGrid);
        Assertions.assertNotNull(monthlyTotalsDataGrid);
    }
}
