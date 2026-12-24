// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.dictionary;

import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.DictionaryKind;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.data.renderer.TextRenderer;
import com.vaadin.flow.router.Route;
import io.jmix.core.Messages;
import io.jmix.flowui.view.*;
import org.springframework.beans.factory.annotation.Autowired;

@Route(value = "dictionaries", layout = MainView.class)
@ViewController(id = "editlab_Dictionary.list")
@ViewDescriptor(path = "dictionary-list-view.xml")
@LookupComponent("dictionariesDataGrid")
@DialogMode(width = "72em")
public class DictionaryListView extends StandardListView<Dictionary> {

    @Autowired
    private Messages messages;

    @ViewComponent
    private MessageBundle messageBundle;

    @Supply(to = "dictionariesDataGrid.office", subject = "renderer")
    private com.vaadin.flow.data.renderer.Renderer<Dictionary> officeColumnRenderer() {
        return new TextRenderer<>(dictionary -> {
            EditorialOffice office = dictionary.getOffice();
            return office != null ? office.getName() : messageBundle.getMessage("sharedOffice");
        });
    }

    @Supply(to = "dictionariesDataGrid.kind", subject = "renderer")
    private com.vaadin.flow.data.renderer.Renderer<Dictionary> kindColumnRenderer() {
        return new TextRenderer<>(dictionary -> {
            DictionaryKind kind = dictionary.getKind();
            if (kind == null) {
                return "";
            }
            return messages.getMessage("com.digitilius.editoriallab.entity/DictionaryKind." + kind.name());
        });
    }
}