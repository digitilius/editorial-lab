// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.digest;

import com.digitilius.editoriallab.entity.DigestItem;
import io.jmix.flowui.view.DialogMode;
import io.jmix.flowui.view.EditedEntityContainer;
import io.jmix.flowui.view.StandardDetailView;
import io.jmix.flowui.view.Subscribe;
import io.jmix.flowui.view.ViewController;
import io.jmix.flowui.view.ViewDescriptor;

@ViewController(id = "editlab_DigestItem.detail")
@ViewDescriptor(path = "digest-item-detail-view.xml")
@EditedEntityContainer("digestItemDc")
@DialogMode(width = "56em")
public class DigestItemDetailView extends StandardDetailView<DigestItem> {

    @Subscribe
    public void onInitEntity(InitEntityEvent<DigestItem> event) {
        event.getEntity().setSelected(false);
    }
}