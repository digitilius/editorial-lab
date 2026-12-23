// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.usagerecord;

import com.digitilius.editoriallab.entity.UsageRecord;
import com.digitilius.editoriallab.service.UsageMonthlyTotalsService;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.router.Route;
import io.jmix.flowui.Notifications;
import io.jmix.flowui.model.CollectionLoader;
import io.jmix.flowui.model.KeyValueCollectionContainer;
import io.jmix.flowui.view.MessageBundle;
import io.jmix.flowui.view.StandardListView;
import io.jmix.flowui.view.Subscribe;
import io.jmix.flowui.view.ViewComponent;
import io.jmix.flowui.view.ViewController;
import io.jmix.flowui.view.ViewDescriptor;
import org.springframework.beans.factory.annotation.Autowired;

@Route(value = "usage-records", layout = MainView.class)
@ViewController(id = "editlab_UsageRecord.list")
@ViewDescriptor(path = "usage-record-list-view.xml")
public class UsageRecordListView extends StandardListView<UsageRecord> {

    @Autowired
    private UsageMonthlyTotalsService usageMonthlyTotalsService;

    @Autowired
    private Notifications notifications;

    @ViewComponent
    private MessageBundle messageBundle;

    @ViewComponent
    private CollectionLoader<UsageRecord> recordsDl;

    @ViewComponent
    private KeyValueCollectionContainer monthlyTotalsDc;

    private boolean truncationWarningShown;

    @Subscribe
    public void onInit(final InitEvent event) {
        recordsDl.addPostLoadListener(loadEvent -> refreshMonthlyTotals());
    }

    private void refreshMonthlyTotals() {
        UsageMonthlyTotalsService.MonthlyTotalsResult result =
                usageMonthlyTotalsService.computeMonthlyTotals(recordsDl.getCondition());
        monthlyTotalsDc.setItems(result.rows());
        if (result.truncated()) {
            if (!truncationWarningShown) {
                notifications.create(messageBundle.getMessage("UsageRecordListView.monthlyTotals.truncated"))
                        .withType(Notifications.Type.WARNING)
                        .show();
                truncationWarningShown = true;
            }
        } else {
            truncationWarningShown = false;
        }
    }
}
