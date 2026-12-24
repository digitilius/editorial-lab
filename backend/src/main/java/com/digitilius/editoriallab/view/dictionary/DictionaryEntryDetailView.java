// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.dictionary;

import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.DictionaryEntryStatus;
import com.digitilius.editoriallab.service.dictionary.DictionaryEntryOfficeSync;
import io.jmix.flowui.view.DialogMode;
import io.jmix.flowui.view.EditedEntityContainer;
import io.jmix.flowui.view.StandardDetailView;
import io.jmix.flowui.view.Subscribe;
import io.jmix.flowui.view.ViewController;
import io.jmix.flowui.view.ViewDescriptor;

@ViewController(id = "editlab_DictionaryEntry.detail")
@ViewDescriptor(path = "dictionary-entry-detail-view.xml")
@EditedEntityContainer("dictionaryEntryDc")
@DialogMode(width = "48em")
public class DictionaryEntryDetailView extends StandardDetailView<DictionaryEntry> {

    @Subscribe
    public void onInitEntity(io.jmix.flowui.view.StandardDetailView.InitEntityEvent<DictionaryEntry> event) {
        DictionaryEntry entry = event.getEntity();
        if (entry.getStatus() == null) {
            entry.setStatus(DictionaryEntryStatus.APPROVED);
        }
    }

    @Subscribe
    public void onBeforeSave(io.jmix.flowui.view.StandardDetailView.BeforeSaveEvent event) {
        DictionaryEntry entry = getEditedEntity();
        if (entry.getDictionary() != null) {
            DictionaryEntryOfficeSync.syncOffice(entry, entry.getDictionary());
        }
    }
}