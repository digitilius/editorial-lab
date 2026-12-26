// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.publicationtarget;

import com.digitilius.editoriallab.entity.PublicationTarget;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.router.Route;
import io.jmix.flowui.view.DialogMode;
import io.jmix.flowui.view.Install;
import io.jmix.flowui.view.LookupComponent;
import io.jmix.flowui.view.StandardListView;
import io.jmix.flowui.view.ViewController;
import io.jmix.flowui.view.ViewDescriptor;

@Route(value = "publication-targets", layout = MainView.class)
@ViewController(id = "editlab_PublicationTarget.list")
@ViewDescriptor(path = "publication-target-list-view.xml")
@LookupComponent("publicationTargetsDataGrid")
@DialogMode(width = "64em")
public class PublicationTargetListView extends StandardListView<PublicationTarget> {

    @Install(to = "publicationTargetsDataGrid.createAction", subject = "initializer")
    private void onCreateInitializer(PublicationTarget entity) {
        entity.setActive(true);
    }
}