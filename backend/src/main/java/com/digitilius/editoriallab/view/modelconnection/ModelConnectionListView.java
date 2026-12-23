// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.modelconnection;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.ModelConnection;
import com.digitilius.editoriallab.service.ModelConnectionCheckResult;
import com.digitilius.editoriallab.service.ModelConnectionCheckService;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.data.renderer.TextRenderer;
import com.vaadin.flow.router.Route;
import io.jmix.flowui.Notifications;
import io.jmix.flowui.component.grid.DataGrid;
import io.jmix.flowui.kit.action.ActionPerformedEvent;
import io.jmix.flowui.view.DialogMode;
import io.jmix.flowui.view.LookupComponent;
import io.jmix.flowui.view.MessageBundle;
import io.jmix.flowui.view.StandardListView;
import io.jmix.flowui.view.Subscribe;
import io.jmix.flowui.view.Supply;
import io.jmix.flowui.view.ViewComponent;
import io.jmix.flowui.view.ViewController;
import io.jmix.flowui.view.ViewDescriptor;
import io.jmix.flowui.view.Install;
import org.springframework.beans.factory.annotation.Autowired;

@Route(value = "model-connections", layout = MainView.class)
@ViewController(id = "editlab_ModelConnection.list")
@ViewDescriptor(path = "model-connection-list-view.xml")
@LookupComponent("modelConnectionsDataGrid")
@DialogMode(width = "72em")
public class ModelConnectionListView extends StandardListView<ModelConnection> {

    @Autowired
    private ModelConnectionCheckService modelConnectionCheckService;
    @Autowired
    private Notifications notifications;

    @ViewComponent
    private MessageBundle messageBundle;
    @ViewComponent
    private DataGrid<ModelConnection> modelConnectionsDataGrid;

    @Supply(to = "modelConnectionsDataGrid.office", subject = "renderer")
    private com.vaadin.flow.data.renderer.Renderer<ModelConnection> officeColumnRenderer() {
        return new TextRenderer<>(connection -> {
            EditorialOffice office = connection.getOffice();
            return office != null ? office.getName() : messageBundle.getMessage("platformOffice");
        });
    }

    @Subscribe("modelConnectionsDataGrid.checkConnectionAction")
    public void onModelConnectionsDataGridCheckConnectionAction(final ActionPerformedEvent event) {
        ModelConnection selected = modelConnectionsDataGrid.getSingleSelectedItem();
        if (selected == null || selected.getId() == null) {
            return;
        }
        showCheckResult(modelConnectionCheckService.check(selected.getId()));
    }

    @Install(to = "modelConnectionsDataGrid.checkConnectionAction", subject = "enabledRule")
    private boolean checkConnectionActionEnabledRule() {
        return modelConnectionsDataGrid.getSingleSelectedItem() != null;
    }

    private void showCheckResult(ModelConnectionCheckResult result) {
        if (result.success()) {
            notifications.create(messageBundle.formatMessage(
                            "checkConnection.success",
                            result.modelName() != null ? result.modelName() : "—", result.latencyMs()))
                    .withType(Notifications.Type.SUCCESS)
                    .show();
            if (result.markedInactive()) {
                notifications.create(messageBundle.getMessage("checkConnection.inactiveWarning"))
                        .withType(Notifications.Type.WARNING)
                        .show();
            }
        } else {
            notifications.create(messageBundle.formatMessage(
                            "checkConnection.failure", result.errorMessage()))
                    .withType(Notifications.Type.ERROR)
                    .show();
        }
    }
}
