// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.article;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.textfield.TextArea;
import com.vaadin.flow.data.selection.SelectionEvent;
import com.vaadin.flow.router.Route;
import io.jmix.core.EntityStates;
import io.jmix.flowui.Dialogs;
import io.jmix.flowui.component.grid.DataGrid;
import io.jmix.flowui.kit.action.ActionPerformedEvent;
import io.jmix.flowui.view.EditedEntityContainer;
import io.jmix.flowui.view.Install;
import io.jmix.flowui.view.MessageBundle;
import io.jmix.flowui.view.StandardDetailView;
import io.jmix.flowui.view.Subscribe;
import io.jmix.flowui.view.ViewComponent;
import io.jmix.flowui.view.ViewController;
import io.jmix.flowui.view.ViewDescriptor;
import org.springframework.beans.factory.annotation.Autowired;

@Route(value = "articles-admin/:id", layout = MainView.class)
@ViewController(id = "editlab_Article.detail")
@ViewDescriptor(path = "article-detail-view.xml")
@EditedEntityContainer("articleDc")
public class ArticleDetailView extends StandardDetailView<Article> {

    @Autowired
    private Dialogs dialogs;

    @Autowired
    private EntityStates entityStates;

    @ViewComponent
    private MessageBundle messageBundle;

    @ViewComponent
    private DataGrid<TextVersion> versionsDataGrid;

    @Subscribe
    public void onInit(final InitEvent event) {
        setReadOnly(true);
    }

    @Subscribe
    public void onBeforeShow(final BeforeShowEvent event) {
        if (!entityStates.isNew(getEditedEntity())) {
            getViewData().loadAll();
        }
    }

    @Subscribe("versionsDataGrid")
    public void onVersionsDataGridSelection(final SelectionEvent<DataGrid<TextVersion>, TextVersion> event) {
        versionsDataGrid.getAction("showPlainTextAction").refreshState();
    }

    @Subscribe("versionsDataGrid.showPlainTextAction")
    public void onVersionsDataGridShowPlainTextAction(final ActionPerformedEvent event) {
        TextVersion selected = versionsDataGrid.getSingleSelectedItem();
        if (selected == null) {
            return;
        }
        String plainText = selected.getPlainText();
        if (plainText == null) {
            plainText = "";
        }
        showPlainTextDialog(plainText);
    }

    @Install(to = "versionsDataGrid.showPlainTextAction", subject = "enabledRule")
    private boolean showPlainTextActionEnabledRule() {
        return versionsDataGrid.getSelectedItems().size() == 1;
    }

    private void showPlainTextDialog(String plainText) {
        TextArea textArea = new TextArea();
        textArea.setReadOnly(true);
        textArea.setWidthFull();
        textArea.setHeight("28em");
        textArea.setValue(plainText);

        Div content = new Div(textArea);
        content.setWidthFull();

        dialogs.createMessageDialog()
                .withHeader(messageBundle.getMessage("showPlainText.title"))
                .withContent(content)
                .withWidth("64em")
                .open();
    }
}
