// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.digest;

import com.digitilius.editoriallab.entity.Digest;
import com.digitilius.editoriallab.entity.DigestItem;
import com.digitilius.editoriallab.entity.DigestStatus;
import com.digitilius.editoriallab.process.DigestCycleProcess;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.router.Route;
import io.jmix.core.EntityStates;
import io.jmix.flowui.view.EditedEntityContainer;
import io.jmix.flowui.view.Install;
import io.jmix.flowui.view.StandardDetailView;
import io.jmix.flowui.view.Subscribe;
import io.jmix.flowui.view.ViewController;
import io.jmix.flowui.view.ViewDescriptor;
import org.springframework.beans.factory.annotation.Autowired;

@Route(value = "digests/:id", layout = MainView.class)
@ViewController(id = "editlab_Digest.detail")
@ViewDescriptor(path = "digest-detail-view.xml")
@EditedEntityContainer("digestDc")
public class DigestDetailView extends StandardDetailView<Digest> {

    @Autowired
    private EntityStates entityStates;

    @Subscribe
    public void onInitEntity(InitEntityEvent<Digest> event) {
        Digest digest = event.getEntity();
        if (digest.getProcessKey() == null) {
            digest.setProcessKey(DigestCycleProcess.PROCESS_KEY);
        }
        if (digest.getStatus() == null) {
            digest.setStatus(DigestStatus.COLLECTING);
        }
    }

    @Install(to = "itemsDataGrid.createAction", subject = "initializer")
    private void itemsDataGridCreateInitializer(DigestItem item) {
        ensureDigestPersisted();
        item.setDigest(getEditedEntity());
    }

    private void ensureDigestPersisted() {
        Digest digest = getEditedEntity();
        if (digest.getOffice() == null) {
            throw new IllegalStateException("Digest office is required before adding items");
        }
        if (entityStates.isNew(digest)) {
            getViewData().getDataContext().save();
        }
    }
}