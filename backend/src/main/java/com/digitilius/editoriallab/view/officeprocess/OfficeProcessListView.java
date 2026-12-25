// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.officeprocess;

import com.digitilius.editoriallab.entity.OfficeProcess;
import com.digitilius.editoriallab.entity.OfficeProcessTrigger;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.router.Route;
import io.jmix.flowui.view.DialogMode;
import io.jmix.flowui.view.LookupComponent;
import io.jmix.flowui.view.StandardListView;
import io.jmix.flowui.view.ViewController;
import io.jmix.flowui.view.ViewDescriptor;

@Route(value = "office-processes", layout = MainView.class)
@ViewController(id = "editlab_OfficeProcess.list")
@ViewDescriptor(path = "office-process-list-view.xml")
@LookupComponent("officeProcessesDataGrid")
@DialogMode(width = "64em")
public class OfficeProcessListView extends StandardListView<OfficeProcess> {

    @io.jmix.flowui.view.Install(to = "officeProcessesDataGrid.createAction", subject = "initializer")
    private void onCreateInitializer(OfficeProcess entity) {
        entity.setTriggerType(OfficeProcessTrigger.MANUAL);
        entity.setIsDefault(false);
        entity.setActive(true);
    }
}