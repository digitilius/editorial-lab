// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.officeprocess;

import com.digitilius.editoriallab.entity.OfficeProcess;
import com.digitilius.editoriallab.entity.OfficeProcessTrigger;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.component.AbstractField;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.router.Route;
import io.jmix.flowui.component.datetimepicker.TypedDateTimePicker;
import io.jmix.flowui.component.select.JmixSelect;
import io.jmix.flowui.view.*;

import java.time.OffsetDateTime;

@Route(value = "office-processes/:id", layout = MainView.class)
@ViewController(id = "editlab_OfficeProcess.detail")
@ViewDescriptor(path = "office-process-detail-view.xml")
@EditedEntityContainer("officeProcessDc")
public class OfficeProcessDetailView extends StandardDetailView<OfficeProcess> {

    @ViewComponent
    private JmixSelect<OfficeProcessTrigger> triggerTypeField;

    @ViewComponent
    private TextField cronField;

    @ViewComponent
    private TextField timeZoneField;

    @ViewComponent
    private TypedDateTimePicker<OffsetDateTime> lastTriggeredAtField;

    @Subscribe
    public void onReady(final ReadyEvent event) {
        refreshScheduleFields();
    }

    @Subscribe("triggerTypeField")
    public void onTriggerTypeFieldComponentValueChange(
            final AbstractField.ComponentValueChangeEvent<JmixSelect<OfficeProcessTrigger>, OfficeProcessTrigger>
                    event) {
        refreshScheduleFields();
    }

    private void refreshScheduleFields() {
        boolean scheduled = getEditedEntity() != null
                && getEditedEntity().getTriggerType() == OfficeProcessTrigger.SCHEDULED;
        cronField.setEnabled(scheduled);
        timeZoneField.setEnabled(scheduled);
        cronField.setVisible(scheduled);
        timeZoneField.setVisible(scheduled);
        lastTriggeredAtField.setVisible(scheduled);
    }
}