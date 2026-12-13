// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.editorialoffice;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EditorialOfficeStatus;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.data.renderer.ComponentRenderer;
import com.vaadin.flow.data.renderer.Renderer;
import com.vaadin.flow.router.Route;
import io.jmix.core.DataManager;
import io.jmix.flowui.Notifications;
import io.jmix.flowui.component.grid.DataGrid;
import io.jmix.flowui.kit.action.ActionPerformedEvent;
import io.jmix.flowui.model.CollectionLoader;
import io.jmix.flowui.view.*;
import org.springframework.beans.factory.annotation.Autowired;

@Route(value = "editorial-offices", layout = MainView.class)
@ViewController(id = "editlab_EditorialOffice.list")
@ViewDescriptor(path = "editorial-office-list-view.xml")
@LookupComponent("officesDataGrid")
@DialogMode(width = "64em")
public class EditorialOfficeListView extends StandardListView<EditorialOffice> {

    @Autowired
    private DataManager dataManager;
    @Autowired
    private Notifications notifications;
    @ViewComponent
    private DataGrid<EditorialOffice> officesDataGrid;
    @ViewComponent
    private CollectionLoader<EditorialOffice> officesDl;
    @ViewComponent
    private MessageBundle messageBundle;

    @Supply(to = "officesDataGrid.membershipCount", subject = "renderer")
    private Renderer<EditorialOffice> membershipCountRenderer() {
        return new ComponentRenderer<>(office -> new Span(String.valueOf(countMemberships(office.getId()))));
    }

    @Subscribe("officesDataGrid.suspendAction")
    public void onOfficesDataGridSuspendAction(final ActionPerformedEvent event) {
        EditorialOffice office = officesDataGrid.getSingleSelectedItem();
        if (office == null || office.getStatus() == EditorialOfficeStatus.SUSPENDED) {
            return;
        }
        office.setStatus(EditorialOfficeStatus.SUSPENDED);
        dataManager.save(office);
        officesDl.load();
        notifications.create(messageBundle.getMessage("officeSuspended"))
                .show();
    }

    @Install(to = "officesDataGrid.suspendAction", subject = "enabledRule")
    private boolean suspendActionEnabledRule() {
        EditorialOffice office = officesDataGrid.getSingleSelectedItem();
        return office != null && office.getStatus() != EditorialOfficeStatus.SUSPENDED;
    }

    private long countMemberships(java.util.UUID officeId) {
        Long count = dataManager.loadValue(
                        "select count(m) from editlab_Membership m where m.office.id = :officeId",
                        Long.class)
                .parameter("officeId", officeId)
                .one();
        return count == null ? 0L : count;
    }
}