// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.officefeedsource;

import com.digitilius.editoriallab.entity.OfficeFeedSource;
import com.digitilius.editoriallab.entity.OfficeFeedSourceKind;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.router.Route;
import io.jmix.flowui.view.DialogMode;
import io.jmix.flowui.view.Install;
import io.jmix.flowui.view.LookupComponent;
import io.jmix.flowui.view.StandardListView;
import io.jmix.flowui.view.ViewController;
import io.jmix.flowui.view.ViewDescriptor;

@Route(value = "office-feed-sources", layout = MainView.class)
@ViewController(id = "editlab_OfficeFeedSource.list")
@ViewDescriptor(path = "office-feed-source-list-view.xml")
@LookupComponent("officeFeedSourcesDataGrid")
@DialogMode(width = "64em")
public class OfficeFeedSourceListView extends StandardListView<OfficeFeedSource> {

    @Install(to = "officeFeedSourcesDataGrid.createAction", subject = "initializer")
    private void onCreateInitializer(OfficeFeedSource entity) {
        entity.setKind(OfficeFeedSourceKind.RSS);
        entity.setActive(true);
    }
}