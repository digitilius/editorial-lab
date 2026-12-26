// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.digest;

import com.digitilius.editoriallab.entity.Digest;
import com.digitilius.editoriallab.entity.DigestStatus;
import com.digitilius.editoriallab.process.DigestCycleProcess;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.router.Route;
import io.jmix.flowui.view.DialogMode;
import io.jmix.flowui.view.Install;
import io.jmix.flowui.view.LookupComponent;
import io.jmix.flowui.view.StandardListView;
import io.jmix.flowui.view.ViewController;
import io.jmix.flowui.view.ViewDescriptor;

@Route(value = "digests", layout = MainView.class)
@ViewController(id = "editlab_Digest.list")
@ViewDescriptor(path = "digest-list-view.xml")
@LookupComponent("digestsDataGrid")
@DialogMode(width = "64em")
public class DigestListView extends StandardListView<Digest> {

    @Install(to = "digestsDataGrid.createAction", subject = "initializer")
    private void onCreateInitializer(Digest entity) {
        entity.setProcessKey(DigestCycleProcess.PROCESS_KEY);
        entity.setStatus(DigestStatus.COLLECTING);
    }
}