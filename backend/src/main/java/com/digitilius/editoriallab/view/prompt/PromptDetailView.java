// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.prompt;

import com.digitilius.editoriallab.entity.Prompt;
import com.digitilius.editoriallab.entity.PromptVersion;
import com.digitilius.editoriallab.service.PromptVersionDiffService;
import com.digitilius.editoriallab.service.PromptVersionService;
import com.digitilius.editoriallab.service.PromptVersionUsage;
import com.digitilius.editoriallab.service.PromptVersionUsageService;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.tabs.Tab;
import com.vaadin.flow.component.textfield.TextArea;
import com.vaadin.flow.data.selection.SelectionEvent;
import com.vaadin.flow.router.Route;
import io.jmix.core.Messages;
import io.jmix.flowui.Dialogs;
import io.jmix.flowui.ViewNavigators;
import io.jmix.flowui.component.grid.DataGrid;
import io.jmix.flowui.component.tabsheet.JmixTabSheet;
import io.jmix.flowui.kit.action.ActionPerformedEvent;
import io.jmix.flowui.model.CollectionLoader;
import io.jmix.flowui.view.EditedEntityContainer;
import io.jmix.flowui.view.Install;
import io.jmix.flowui.view.MessageBundle;
import io.jmix.flowui.view.StandardDetailView;
import io.jmix.flowui.view.Subscribe;
import io.jmix.flowui.view.ViewComponent;
import io.jmix.flowui.view.ViewController;
import io.jmix.flowui.view.ViewDescriptor;
import org.springframework.beans.factory.annotation.Autowired;
import io.jmix.core.EntityStates;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

@Route(value = "prompts/:id", layout = MainView.class)
@ViewController(id = "editlab_Prompt.detail")
@ViewDescriptor(path = "prompt-detail-view.xml")
@EditedEntityContainer("promptDc")
public class PromptDetailView extends StandardDetailView<Prompt> {

    @Autowired
    private PromptVersionService promptVersionService;
    @Autowired
    private PromptVersionDiffService promptVersionDiffService;
    @Autowired
    private PromptVersionUsageService promptVersionUsageService;
    @Autowired
    private Dialogs dialogs;
    @Autowired
    private Messages messages;
    @Autowired
    private ViewNavigators viewNavigators;
    @Autowired
    private EntityStates entityStates;

    @ViewComponent
    private MessageBundle messageBundle;
    @ViewComponent
    private CollectionLoader<PromptVersion> versionsDl;
    @ViewComponent
    private DataGrid<PromptVersion> versionsDataGrid;
    @ViewComponent
    private io.jmix.flowui.kit.action.Action compareVersionsAction;
    @ViewComponent
    private io.jmix.flowui.kit.action.Action usageAction;

    @Subscribe
    public void onInit(final InitEvent event) {
        versionsDataGrid.setSelectionMode(Grid.SelectionMode.MULTI);
    }

    @Subscribe
    public void onBeforeShow(final BeforeShowEvent event) {
        if (!entityStates.isNew(getEditedEntity())) {
            getViewData().loadAll();
        }
        refreshVersionActionStates();
    }

    @Subscribe("versionsDataGrid")
    public void onVersionsDataGridSelection(final SelectionEvent<DataGrid<PromptVersion>, PromptVersion> event) {
        refreshVersionActionStates();
    }

    @Subscribe("createDraftAction")
    public void onCreateDraftAction(final ActionPerformedEvent event) {
        UUID promptId = getEditedEntity().getId();
        if (promptId == null) {
            return;
        }
        PromptVersion draft = promptVersionService.createDraft(promptId, null);
        versionsDl.load();
        viewNavigators.detailView(this, PromptVersion.class)
                .editEntity(draft)
                .withBackwardNavigation(true)
                .navigate();
    }

    @Subscribe("compareVersionsAction")
    public void onCompareVersionsAction(final ActionPerformedEvent event) {
        List<PromptVersion> selected = new ArrayList<>(versionsDataGrid.getSelectedItems());
        if (selected.size() != 2) {
            return;
        }
        selected.sort(Comparator.comparing(PromptVersion::getNumber));
        PromptVersion older = selected.get(0);
        PromptVersion newer = selected.get(1);
        String diffText = promptVersionDiffService.diff(older.getId(), newer.getId());
        String title = messageBundle.formatMessage("compareDialog.title", older.getNumber(), newer.getNumber());
        showDiffDialog(title, diffText);
    }

    @Subscribe("usageAction")
    public void onUsageAction(final ActionPerformedEvent event) {
        PromptVersion selected = versionsDataGrid.getSelectedItems().stream().findFirst().orElse(null);
        if (selected == null) {
            return;
        }
        PromptVersionUsage usage = promptVersionUsageService.loadUsage(selected.getId());
        showUsageDialog(selected.getNumber(), usage);
    }

    @Install(to = "createDraftAction", subject = "enabledRule")
    private boolean createDraftActionEnabledRule() {
        return !entityStates.isNew(getEditedEntity()) && getEditedEntity().getId() != null;
    }

    @Install(to = "compareVersionsAction", subject = "enabledRule")
    private boolean compareVersionsActionEnabledRule() {
        return versionsDataGrid.getSelectedItems().size() == 2;
    }

    @Install(to = "usageAction", subject = "enabledRule")
    private boolean usageActionEnabledRule() {
        return versionsDataGrid.getSelectedItems().size() == 1;
    }

    private void refreshVersionActionStates() {
        int selectedCount = versionsDataGrid.getSelectedItems().size();
        compareVersionsAction.setEnabled(selectedCount == 2);
        usageAction.setEnabled(selectedCount == 1);
    }

    private void showDiffDialog(String title, String diffText) {
        TextArea diffArea = new TextArea();
        diffArea.setReadOnly(true);
        diffArea.setWidthFull();
        diffArea.setHeight("28em");
        diffArea.setValue(diffText);
        diffArea.addClassName("editlab-processes-view__diff");

        Div content = new Div(diffArea);
        content.setWidthFull();

        dialogs.createMessageDialog()
                .withHeader(title)
                .withContent(content)
                .withWidth("64em")
                .open();
    }

    private void showUsageDialog(int versionNumber, PromptVersionUsage usage) {
        String header = messageBundle.formatMessage("usageDialog.title", versionNumber);
        if (usage.isEmpty()) {
            dialogs.createMessageDialog()
                    .withHeader(header)
                    .withContent(new Span(messageBundle.getMessage("usageDialog.empty")))
                    .withWidth("48em")
                    .open();
            return;
        }

        JmixTabSheet tabSheet = new JmixTabSheet();
        tabSheet.setWidthFull();

        Tab checkRunsTab = new Tab(messageBundle.formatMessage(
                "usageDialog.tab.checkRuns", usage.checkRuns().size()));
        tabSheet.add(checkRunsTab, buildCheckRunsGrid(usage.checkRuns()));

        Tab chatTab = new Tab(messageBundle.formatMessage(
                "usageDialog.tab.chatMessages", usage.chatMessages().size()));
        tabSheet.add(chatTab, buildChatMessagesGrid(usage.chatMessages()));

        Tab textVersionsTab = new Tab(messageBundle.formatMessage(
                "usageDialog.tab.textVersions", usage.textVersions().size()));
        tabSheet.add(textVersionsTab, buildTextVersionsGrid(usage.textVersions()));

        Div content = new Div(tabSheet);
        content.setWidthFull();

        dialogs.createMessageDialog()
                .withHeader(header)
                .withContent(content)
                .withWidth("72em")
                .open();
    }

    private Grid<PromptVersionUsage.CheckRunUsageRow> buildCheckRunsGrid(
            List<PromptVersionUsage.CheckRunUsageRow> rows) {
        Grid<PromptVersionUsage.CheckRunUsageRow> grid = new Grid<>();
        grid.setItems(rows);
        grid.setWidthFull();
        grid.setAllRowsVisible(true);
        grid.addColumn(PromptVersionUsage.CheckRunUsageRow::startedAt)
                .setHeader(messageBundle.getMessage("usageDialog.column.startedAt"));
        grid.addColumn(PromptVersionUsage.CheckRunUsageRow::articleSummary)
                .setHeader(messageBundle.getMessage("usageDialog.column.article"));
        grid.addColumn(row -> enumCaption(row.checkType()))
                .setHeader(messageBundle.getMessage("usageDialog.column.checkType"));
        grid.addColumn(row -> enumCaption(row.status()))
                .setHeader(messageBundle.getMessage("usageDialog.column.status"));
        grid.addColumn(PromptVersionUsage.CheckRunUsageRow::error)
                .setHeader(messageBundle.getMessage("usageDialog.column.error"));
        return grid;
    }

    private Grid<PromptVersionUsage.ChatMessageUsageRow> buildChatMessagesGrid(
            List<PromptVersionUsage.ChatMessageUsageRow> rows) {
        Grid<PromptVersionUsage.ChatMessageUsageRow> grid = new Grid<>();
        grid.setItems(rows);
        grid.setWidthFull();
        grid.setAllRowsVisible(true);
        grid.addColumn(PromptVersionUsage.ChatMessageUsageRow::at)
                .setHeader(messageBundle.getMessage("usageDialog.column.at"));
        grid.addColumn(PromptVersionUsage.ChatMessageUsageRow::articleSummary)
                .setHeader(messageBundle.getMessage("usageDialog.column.article"));
        grid.addColumn(row -> enumCaption(row.authorKind()))
                .setHeader(messageBundle.getMessage("usageDialog.column.authorKind"));
        grid.addColumn(PromptVersionUsage.ChatMessageUsageRow::textExcerpt)
                .setHeader(messageBundle.getMessage("usageDialog.column.textExcerpt"));
        return grid;
    }

    private Grid<PromptVersionUsage.TextVersionUsageRow> buildTextVersionsGrid(
            List<PromptVersionUsage.TextVersionUsageRow> rows) {
        Grid<PromptVersionUsage.TextVersionUsageRow> grid = new Grid<>();
        grid.setItems(rows);
        grid.setWidthFull();
        grid.setAllRowsVisible(true);
        grid.addColumn(PromptVersionUsage.TextVersionUsageRow::number)
                .setHeader(messageBundle.getMessage("usageDialog.column.number"));
        grid.addColumn(PromptVersionUsage.TextVersionUsageRow::articleSummary)
                .setHeader(messageBundle.getMessage("usageDialog.column.article"));
        grid.addColumn(row -> enumCaption(row.reason()))
                .setHeader(messageBundle.getMessage("usageDialog.column.reason"));
        grid.addColumn(row -> enumCaption(row.authorKind()))
                .setHeader(messageBundle.getMessage("usageDialog.column.authorKind"));
        return grid;
    }

    private String enumCaption(Object enumValue) {
        if (enumValue == null) {
            return "";
        }
        if (enumValue instanceof Enum<?> enumConstant) {
            return messages.getMessage(enumConstant.getClass(), enumConstant.name());
        }
        return String.valueOf(enumValue);
    }
}