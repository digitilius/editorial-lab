// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.officefeedsource;

import com.digitilius.editoriallab.entity.OfficeFeedSource;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.router.Route;
import io.jmix.flowui.view.EditedEntityContainer;
import io.jmix.flowui.view.StandardDetailView;
import io.jmix.flowui.view.ViewController;
import io.jmix.flowui.view.ViewDescriptor;

@Route(value = "office-feed-sources/:id", layout = MainView.class)
@ViewController(id = "editlab_OfficeFeedSource.detail")
@ViewDescriptor(path = "office-feed-source-detail-view.xml")
@EditedEntityContainer("officeFeedSourceDc")
public class OfficeFeedSourceDetailView extends StandardDetailView<OfficeFeedSource> {
}