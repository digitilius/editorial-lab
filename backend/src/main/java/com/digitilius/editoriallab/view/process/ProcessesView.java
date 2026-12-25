// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.process;

import com.digitilius.editoriallab.process.ArticleCycleProcess;
import com.digitilius.editoriallab.entity.ProcessDefinition;
import com.digitilius.editoriallab.entity.ProcessVersion;
import com.digitilius.editoriallab.entity.ProcessVersionStatus;
import com.digitilius.editoriallab.service.ProcessVersionDeployException;
import com.digitilius.editoriallab.service.ProcessVersionDeployResult;
import com.digitilius.editoriallab.service.ProcessVersionDeployService;
import com.digitilius.editoriallab.service.ProcessVersionService;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.data.renderer.ComponentRenderer;
import com.vaadin.flow.data.renderer.Renderer;
import com.vaadin.flow.data.selection.SelectionEvent;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.router.RouteParam;
import com.vaadin.flow.router.RouteParameters;
import io.jmix.flowui.Dialogs;
import io.jmix.flowui.Notifications;
import io.jmix.flowui.ViewNavigators;
import io.jmix.flowui.action.DialogAction;
import io.jmix.flowui.component.grid.DataGrid;
import io.jmix.flowui.kit.action.ActionPerformedEvent;
import io.jmix.flowui.model.CollectionContainer;
import io.jmix.flowui.model.CollectionLoader;
import io.jmix.flowui.view.Install;
import io.jmix.flowui.view.MessageBundle;
import io.jmix.flowui.view.StandardView;
import io.jmix.flowui.view.Subscribe;
import io.jmix.flowui.view.Target;
import io.jmix.flowui.view.Supply;
import io.jmix.flowui.view.ViewComponent;
import io.jmix.flowui.view.ViewController;
import io.jmix.flowui.view.ViewDescriptor;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Comparator;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Route(value = "processes", layout = MainView.class)
@ViewController(id = "editlab_Processes")
@ViewDescriptor(path = "processes-view.xml")
public class ProcessesView extends StandardView {

    @Autowired
    private ProcessVersionService processVersionService;

    @Autowired
    private ProcessVersionDeployService processVersionDeployService;

    @Autowired
    private Dialogs dialogs;

    @Autowired
    private Notifications notifications;

    @Autowired
    private ViewNavigators viewNavigators;

    @ViewComponent
    private MessageBundle messageBundle;

    @ViewComponent
    private io.jmix.flowui.kit.action.Action openInEditorAction;

    @ViewComponent
    private io.jmix.flowui.kit.action.Action diffPreviousAction;

    @ViewComponent
    private io.jmix.flowui.kit.action.Action diffClasspathAction;

    @ViewComponent
    private io.jmix.flowui.kit.action.Action deployVersionAction;

    @ViewComponent
    private DataGrid<ProcessDefinition> definitionsDataGrid;

    @ViewComponent
    private DataGrid<ProcessVersion> versionsDataGrid;

    @ViewComponent
    private CollectionContainer<ProcessDefinition> definitionsDc;

    @ViewComponent
    private CollectionContainer<ProcessVersion> versionsDc;

    @ViewComponent
    private CollectionLoader<ProcessVersion> versionsDl;

    @ViewComponent
    private CollectionLoader<ProcessDefinition> definitionsDl;

    private UUID selectedDefinitionId;
    private UUID pendingSelectVersionId;
    private boolean selectDefaultOnNextVersionsLoad;
    private boolean suppressDefinitionSelection;

    @Subscribe
    public void onInit(final InitEvent event) {
        versionsDl.setParameter("definitionId", new UUID(0L, 0L));
        versionsDataGrid.addSelectionListener(selectionEvent -> refreshVersionActions());
        versionsDataGrid.addItemDoubleClickListener(doubleClickEvent -> {
            ProcessVersion version = doubleClickEvent.getItem();
            if (version != null) {
                navigateToEditor(version);
            }
        });
    }

    @Subscribe(id = "definitionsDl", target = Target.DATA_LOADER)
    public void onDefinitionsDlPostLoad(final CollectionLoader.PostLoadEvent<ProcessDefinition> event) {
        if (selectedDefinitionId != null) {
            return;
        }
        definitionsDc.getItems().stream().findFirst().ifPresent(this::activateDefinition);
    }

    @Subscribe(id = "versionsDl", target = Target.DATA_LOADER)
    public void onVersionsDlPostLoad(final CollectionLoader.PostLoadEvent<ProcessVersion> event) {
        if (pendingSelectVersionId != null) {
            UUID targetId = pendingSelectVersionId;
            pendingSelectVersionId = null;
            findVersionInGrid(targetId).ifPresent(versionsDataGrid::select);
            return;
        }
        if (!selectDefaultOnNextVersionsLoad) {
            return;
        }
        selectDefaultOnNextVersionsLoad = false;
        definitionsDc.getItems().stream()
                .filter(definition -> Objects.equals(definition.getId(), selectedDefinitionId))
                .findFirst()
                .ifPresent(this::selectDefaultVersionInGrid);
    }

    @Subscribe("definitionsDataGrid")
    public void onDefinitionsDataGridSelection(final SelectionEvent<DataGrid<ProcessDefinition>, ProcessDefinition> event) {
        if (suppressDefinitionSelection) {
            return;
        }
        ProcessDefinition selected = event.getFirstSelectedItem().orElse(null);
        if (selected == null || Objects.equals(selected.getId(), selectedDefinitionId)) {
            return;
        }
        activateDefinition(selected);
    }

    @Subscribe("openInEditorAction")
    public void onOpenInEditorAction(final ActionPerformedEvent event) {
        ProcessVersion selected = versionsDataGrid.getSingleSelectedItem();
        if (selected == null) {
            return;
        }
        navigateToEditor(selected);
    }

    @Subscribe("diffPreviousAction")
    public void onDiffPreviousAction(final ActionPerformedEvent event) {
        ProcessVersion selected = versionsDataGrid.getSingleSelectedItem();
        if (selected == null) {
            return;
        }
        String diffText = processVersionService.diffWithPrevious(selected.getId());
        ProcessVersionUiSupport.showDiffDialog(
                dialogs, messageBundle.getMessage("diffDialog.title.previous"), diffText);
    }

    @Subscribe("deployVersionAction")
    public void onDeployVersionAction(final ActionPerformedEvent event) {
        ProcessVersion selected = versionsDataGrid.getSingleSelectedItem();
        if (selected == null) {
            return;
        }
        int versionNo = selected.getVersionNo();
        dialogs.createOptionDialog()
                .withHeader(messageBundle.getMessage("deployConfirm.header"))
                .withText(messageBundle.formatMessage("deployConfirm.body", versionNo))
                .withActions(
                        new DialogAction(DialogAction.Type.OK)
                                .withText(messageBundle.getMessage("deployVersionAction.text"))
                                .withHandler(ignored -> runDeploy(selected.getId(), versionNo)),
                        new DialogAction(DialogAction.Type.CANCEL)
                                .withText(messageBundle.getMessage("unsavedChangesConfirm.cancel")))
                .open();
    }

    @Subscribe("diffClasspathAction")
    public void onDiffClasspathAction(final ActionPerformedEvent event) {
        ProcessVersion selected = versionsDataGrid.getSingleSelectedItem();
        if (selected == null) {
            return;
        }
        String persistedXml = processVersionService.loadBpmnXml(selected.getId());
        String diffText = processVersionService.diffWithClasspathSeed(persistedXml);
        ProcessVersionUiSupport.showDiffDialog(
                dialogs, messageBundle.getMessage("diffDialog.title.classpath"), diffText);
    }

    @Install(to = "diffPreviousAction", subject = "enabledRule")
    private boolean diffPreviousEnabled() {
        return versionsDataGrid.getSingleSelectedItem() != null;
    }

    @Install(to = "diffClasspathAction", subject = "enabledRule")
    private boolean diffClasspathEnabled() {
        ProcessVersion selected = versionsDataGrid.getSingleSelectedItem();
        return selected != null
                && selected.getDefinition() != null
                && ArticleCycleProcess.PROCESS_KEY.equals(selected.getDefinition().getKey());
    }

    @Install(to = "openInEditorAction", subject = "enabledRule")
    private boolean openInEditorEnabled() {
        return versionsDataGrid.getSingleSelectedItem() != null;
    }

    @Install(to = "deployVersionAction", subject = "enabledRule")
    private boolean deployVersionEnabled() {
        ProcessVersion selected = versionsDataGrid.getSingleSelectedItem();
        if (selected == null) {
            return false;
        }
        ProcessVersionStatus status = selected.getStatus();
        return status == ProcessVersionStatus.VALIDATED || status == ProcessVersionStatus.DEPLOYED;
    }

    @Supply(to = "definitionsDataGrid.deployedVersionNo", subject = "renderer")
    private Renderer<ProcessDefinition> deployedVersionNoRenderer() {
        return new ComponentRenderer<>(definition -> {
            ProcessVersion deployed = definition.getDeployedVersion();
            if (deployed == null || deployed.getVersionNo() == null) {
                return new Span("");
            }
            return new Span(String.valueOf(deployed.getVersionNo()));
        });
    }

    @Supply(to = "versionsDataGrid.deployedMarker", subject = "renderer")
    private Renderer<ProcessVersion> deployedMarkerRenderer() {
        return new ComponentRenderer<>(version -> {
            ProcessDefinition definition = definitionsDataGrid.getSingleSelectedItem();
            if (definition == null || definition.getDeployedVersion() == null) {
                return new Span("");
            }
            if (Objects.equals(definition.getDeployedVersion().getId(), version.getId())) {
                return new Span(messageBundle.getMessage("deployedMarker.yes"));
            }
            return new Span("");
        });
    }

    private void refreshVersionActions() {
        openInEditorAction.refreshState();
        diffPreviousAction.refreshState();
        diffClasspathAction.refreshState();
        deployVersionAction.refreshState();
    }

    private void activateDefinition(ProcessDefinition definition) {
        selectedDefinitionId = definition.getId();
        selectDefaultOnNextVersionsLoad = true;
        versionsDl.setParameter("definitionId", definition.getId());
        versionsDl.load();

        suppressDefinitionSelection = true;
        definitionsDataGrid.select(definition);
        suppressDefinitionSelection = false;
    }

    private void selectDefaultVersionInGrid(ProcessDefinition definition) {
        ProcessVersion deployed = definition.getDeployedVersion();
        Optional<ProcessVersion> defaultVersion = Optional.empty();
        if (deployed != null) {
            defaultVersion = findVersionInGrid(deployed.getId());
        }
        if (defaultVersion.isEmpty()) {
            defaultVersion = versionsDc.getItems().stream()
                    .max(Comparator.comparing(ProcessVersion::getVersionNo));
        }
        defaultVersion.ifPresent(versionsDataGrid::select);
    }

    private void navigateToEditor(ProcessVersion version) {
        viewNavigators.view(this, ProcessBpmnEditorView.class)
                .withRouteParameters(new RouteParameters(
                        new RouteParam("versionId", version.getId().toString())))
                .navigate();
    }

    private void runDeploy(UUID versionId, int versionNo) {
        try {
            ProcessVersionDeployResult result = processVersionDeployService.deployVersion(versionId);
            ProcessVersionUiSupport.showDeployResultDialog(dialogs, messageBundle, result, versionNo);
            if (result.dbUpdated()) {
                notifications.create(messageBundle.formatMessage("deploySuccess", versionNo)).show();
                pendingSelectVersionId = versionId;
                definitionsDl.load();
                suppressDefinitionSelection = true;
                findDefinitionInGrid(selectedDefinitionId).ifPresent(definitionsDataGrid::select);
                suppressDefinitionSelection = false;
                versionsDl.load();
            }
        } catch (ProcessVersionDeployException exception) {
            notifications.create(ProcessVersionUiSupport.resolveDeployErrorMessage(exception, messageBundle))
                    .withType(Notifications.Type.ERROR)
                    .show();
        }
    }

    private Optional<ProcessVersion> findVersionInGrid(UUID versionId) {
        if (versionId == null) {
            return Optional.empty();
        }
        return versionsDc.getItems().stream()
                .filter(version -> Objects.equals(version.getId(), versionId))
                .findFirst();
    }

    private Optional<ProcessDefinition> findDefinitionInGrid(UUID definitionId) {
        if (definitionId == null) {
            return Optional.empty();
        }
        return definitionsDc.getItems().stream()
                .filter(definition -> Objects.equals(definition.getId(), definitionId))
                .findFirst();
    }
}