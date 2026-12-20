// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.modelconnection;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.ModelConnection;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.data.renderer.TextRenderer;
import com.vaadin.flow.router.Route;
import io.jmix.flowui.view.DialogMode;
import io.jmix.flowui.view.LookupComponent;
import io.jmix.flowui.view.MessageBundle;
import io.jmix.flowui.view.StandardListView;
import io.jmix.flowui.view.Supply;
import io.jmix.flowui.view.ViewComponent;
import io.jmix.flowui.view.ViewController;
import io.jmix.flowui.view.ViewDescriptor;

@Route(value = "model-connections", layout = MainView.class)
@ViewController(id = "editlab_ModelConnection.list")
@ViewDescriptor(path = "model-connection-list-view.xml")
@LookupComponent("modelConnectionsDataGrid")
@DialogMode(width = "72em")
public class ModelConnectionListView extends StandardListView<ModelConnection> {

    @ViewComponent
    private MessageBundle messageBundle;

    @Supply(to = "modelConnectionsDataGrid.office", subject = "renderer")
    private com.vaadin.flow.data.renderer.Renderer<ModelConnection> officeColumnRenderer() {
        return new TextRenderer<>(connection -> {
            EditorialOffice office = connection.getOffice();
            return office != null ? office.getName() : messageBundle.getMessage("platformOffice");
        });
    }
}