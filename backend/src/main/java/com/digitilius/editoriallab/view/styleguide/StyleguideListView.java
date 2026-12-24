// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.styleguide;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Styleguide;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.data.renderer.TextRenderer;
import com.vaadin.flow.router.Route;
import io.jmix.flowui.view.*;

@Route(value = "styleguides", layout = MainView.class)
@ViewController(id = "editlab_Styleguide.list")
@ViewDescriptor(path = "styleguide-list-view.xml")
@LookupComponent("styleguidesDataGrid")
@DialogMode(width = "72em")
public class StyleguideListView extends StandardListView<Styleguide> {

    @ViewComponent
    private MessageBundle messageBundle;

    @Supply(to = "styleguidesDataGrid.office", subject = "renderer")
    private com.vaadin.flow.data.renderer.Renderer<Styleguide> officeColumnRenderer() {
        return new TextRenderer<>(sg -> {
            EditorialOffice office = sg.getOffice();
            return office != null ? office.getName() : messageBundle.getMessage("sharedOffice");
        });
    }
}