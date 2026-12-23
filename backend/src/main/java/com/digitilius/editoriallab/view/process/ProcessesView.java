// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.process;

import com.digitilius.editoriallab.entity.ProcessDefinition;
import com.digitilius.editoriallab.entity.ProcessVersion;
import com.digitilius.editoriallab.entity.ProcessVersionStatus;
import com.digitilius.editoriallab.process.validation.ArticleCycleBpmnValidator;
import com.digitilius.editoriallab.service.ProcessVersionDeployException;
import com.digitilius.editoriallab.service.ProcessVersionDeployResult;
import com.digitilius.editoriallab.service.ProcessVersionDeployService;
import com.digitilius.editoriallab.service.ProcessVersionException;
import com.digitilius.editoriallab.service.ProcessVersionService;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextArea;
import com.vaadin.flow.data.renderer.ComponentRenderer;
import com.vaadin.flow.data.renderer.Renderer;
import com.vaadin.flow.data.selection.SelectionEvent;
import com.vaadin.flow.router.Route;
import io.jmix.core.Messages;
import io.jmix.flowui.Dialogs;
import io.jmix.flowui.Notifications;
import io.jmix.flowui.action.DialogAction;
import io.jmix.flowui.app.inputdialog.DialogActions;
import io.jmix.flowui.app.inputdialog.DialogOutcome;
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

import static io.jmix.flowui.app.inputdialog.InputParameter.stringParameter;

@Route(value = "processes", layout = MainView.class)
@ViewController(id = "editlab_Processes")
@ViewDescriptor(path = "processes-view.xml")
public class ProcessesView extends StandardView {

    @Autowired
    private Messages messages;

    @Autowired
    private ArticleCycleBpmnValidator articleCycleBpmnValidator;

    @Autowired
    private ProcessVersionService processVersionService;

    @Autowired
    private ProcessVersionDeployService processVersionDeployService;

    @Autowired
    private Dialogs dialogs;

    @Autowired
    private Notifications notifications;

    @ViewComponent
    private MessageBundle messageBundle;

    @ViewComponent
    private VerticalLayout editorBox;

    @ViewComponent
    private io.jmix.flowui.kit.action.Action saveNewVersionAction;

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

    private FlowableBpmnEditorComponent editor;
    private UUID loadedVersionId;
    private UUID selectedDefinitionId;
    private UUID pendingSelectVersionId;
    private boolean selectDefaultOnNextVersionsLoad;
    private boolean suppressDefinitionSelection;
    private boolean suppressVersionSelection;

    @Subscribe
    public void onInit(final InitEvent event) {
        versionsDl.setParameter("definitionId", new UUID(0L, 0L));
        editor = new FlowableBpmnEditorComponent(messages, articleCycleBpmnValidator);
        editor.setSizeFull();
        editorBox.add(editor);
        versionsDataGrid.addSelectionListener(selectionEvent -> refreshVersionActions());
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
            findVersionInGrid(targetId).ifPresent(version -> {
                suppressVersionSelection = true;
                versionsDataGrid.select(version);
                suppressVersionSelection = false;
            });
            return;
        }
        if (!selectDefaultOnNextVersionsLoad) {
            return;
        }
        selectDefaultOnNextVersionsLoad = false;
        definitionsDc.getItems().stream()
                .filter(definition -> Objects.equals(definition.getId(), selectedDefinitionId))
                .findFirst()
                .ifPresent(this::selectAndOpenDefaultVersion);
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
        if (editor.isDirty()) {
            suppressDefinitionSelection = true;
            findDefinitionInGrid(selectedDefinitionId).ifPresent(definitionsDataGrid::select);
            suppressDefinitionSelection = false;

            ProcessDefinition target = selected;
            confirmDiscardUnsaved(() -> activateDefinition(target));
        } else {
            activateDefinition(selected);
        }
    }

    @Subscribe("versionsDataGrid")
    public void onVersionsDataGridSelection(final SelectionEvent<DataGrid<ProcessVersion>, ProcessVersion> event) {
        if (suppressVersionSelection) {
            return;
        }
        ProcessVersion selected = event.getFirstSelectedItem().orElse(null);
        if (selected == null || Objects.equals(selected.getId(), loadedVersionId)) {
            return;
        }
        if (editor.isDirty()) {
            suppressVersionSelection = true;
            findVersionInGrid(loadedVersionId).ifPresent(versionsDataGrid::select);
            suppressVersionSelection = false;

            ProcessVersion target = selected;
            confirmDiscardUnsaved(() -> {
                suppressVersionSelection = true;
                versionsDataGrid.select(target);
                suppressVersionSelection = false;
                openVersion(target);
            });
        } else {
            openVersion(selected);
        }
    }

    @Subscribe("saveNewVersionAction")
    public void onSaveNewVersionAction(final ActionPerformedEvent event) {
        ProcessDefinition definition = definitionsDataGrid.getSingleSelectedItem();
        if (definition == null) {
            return;
        }
        UUID definitionId = definition.getId();
        dialogs.createInputDialog(this)
                .withHeader(messageBundle.getMessage("saveComment.header"))
                .withParameters(
                        stringParameter("comment")
                                .withLabel(messageBundle.getMessage("saveComment.label"))
                                .withRequired(false))
                .withActions(DialogActions.OK_CANCEL)
                .withCloseListener(closeEvent -> {
                    if (!closeEvent.closedWith(DialogOutcome.OK)) {
                        return;
                    }
                    String comment = closeEvent.getValue("comment");
                    runSaveOnEditorXml(definitionId, comment);
                })
                .open();
    }

    @Subscribe("diffPreviousAction")
    public void onDiffPreviousAction(final ActionPerformedEvent event) {
        ProcessVersion selected = versionsDataGrid.getSingleSelectedItem();
        if (selected == null) {
            return;
        }
        // Diff uses persisted XML for the selected grid row, not the unsaved editor buffer.
        String diffText = processVersionService.diffWithPrevious(selected.getId());
        showDiffDialog(messageBundle.getMessage("diffDialog.title.previous"), diffText);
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
        // Diff uses persisted XML for the selected grid row, not the unsaved editor buffer.
        String persistedXml = processVersionService.loadBpmnXml(selected.getId());
        String diffText = processVersionService.diffWithClasspathSeed(persistedXml);
        showDiffDialog(messageBundle.getMessage("diffDialog.title.classpath"), diffText);
    }

    @Install(to = "diffPreviousAction", subject = "enabledRule")
    private boolean diffPreviousEnabled() {
        return versionsDataGrid.getSingleSelectedItem() != null;
    }

    @Install(to = "diffClasspathAction", subject = "enabledRule")
    private boolean diffClasspathEnabled() {
        return versionsDataGrid.getSingleSelectedItem() != null;
    }

    @Install(to = "saveNewVersionAction", subject = "enabledRule")
    private boolean saveNewVersionEnabled() {
        return definitionsDataGrid.getSingleSelectedItem() != null;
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
        saveNewVersionAction.refreshState();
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

    private void selectAndOpenDefaultVersion(ProcessDefinition definition) {
        ProcessVersion deployed = definition.getDeployedVersion();
        Optional<ProcessVersion> defaultVersion = Optional.empty();
        if (deployed != null) {
            defaultVersion = findVersionInGrid(deployed.getId());
        }
        if (defaultVersion.isEmpty()) {
            defaultVersion = versionsDc.getItems().stream()
                    .max(Comparator.comparing(ProcessVersion::getVersionNo));
        }
        defaultVersion.ifPresent(this::openVersion);
    }

    private void openVersion(ProcessVersion version) {
        String xml = processVersionService.loadBpmnXml(version.getId());
        editor.setXml(xml);
        editor.runValidation();
        loadedVersionId = version.getId();

        suppressVersionSelection = true;
        versionsDataGrid.select(version);
        suppressVersionSelection = false;
    }

    private void runSaveOnEditorXml(UUID definitionId, String comment) {
        Optional<com.vaadin.flow.component.UI> uiOptional = getUI();
        if (uiOptional.isEmpty()) {
            return;
        }
        com.vaadin.flow.component.UI ui = uiOptional.get();
        editor.requestXml().thenAccept(xml -> ui.access(() -> {
            if (xml == null || xml.isBlank()) {
                notifications.create(messageBundle.getMessage("editorNotReady"))
                        .withType(Notifications.Type.ERROR)
                        .show();
                return;
            }
            try {
                ProcessVersion saved = processVersionService.saveNewVersion(definitionId, xml, comment);
                String statusLabel = messages.getMessage(
                        ProcessVersionStatus.class, saved.getStatus().name());
                String message = messageBundle.formatMessage(
                        "saveSuccess", saved.getVersionNo(), statusLabel);
                notifications.create(message).show();

                loadedVersionId = saved.getId();
                editor.setXml(saved.getBpmnXml());
                editor.runValidation();
                pendingSelectVersionId = saved.getId();
                versionsDl.load();
            } catch (ProcessVersionException exception) {
                notifications.create(resolveErrorMessage(exception))
                        .withType(Notifications.Type.ERROR)
                        .show();
            }
        }));
    }

    private String resolveErrorMessage(ProcessVersionException exception) {
        return switch (exception.getCode()) {
            case BLANK_XML -> messageBundle.getMessage("saveFailed.blankXml");
            case CONCURRENT_VERSION -> messageBundle.getMessage("saveFailed.concurrentVersion");
            case DEFINITION_NOT_FOUND -> messageBundle.getMessage("saveFailed.definitionNotFound");
            case VERSION_NOT_FOUND -> messageBundle.getMessage("saveFailed.versionNotFound");
        };
    }

    private void runDeploy(UUID versionId, int versionNo) {
        try {
            ProcessVersionDeployResult result = processVersionDeployService.deployVersion(versionId);
            showDeployResultDialog(result, versionNo);
            if (result.dbUpdated()) {
                notifications.create(messageBundle.formatMessage("deploySuccess", versionNo)).show();
                pendingSelectVersionId = versionId;
                definitionsDl.load();
                // Reloading definitions clears the grid selection; restore it without reopening a version.
                suppressDefinitionSelection = true;
                findDefinitionInGrid(selectedDefinitionId).ifPresent(definitionsDataGrid::select);
                suppressDefinitionSelection = false;
                versionsDl.load();
            }
        } catch (ProcessVersionDeployException exception) {
            notifications.create(resolveDeployErrorMessage(exception))
                    .withType(Notifications.Type.ERROR)
                    .show();
        }
    }

    private String resolveDeployErrorMessage(ProcessVersionDeployException exception) {
        return switch (exception.getCode()) {
            case ENGINE_DISABLED -> messageBundle.getMessage("deployFailed.engineDisabled");
            case ILLEGAL_STATUS -> messageBundle.getMessage("deployFailed.illegalStatus");
            case VALIDATION_ERRORS -> messageBundle.getMessage("deployFailed.validationErrors");
            case VERSION_NOT_FOUND -> messageBundle.getMessage("deployFailed.versionNotFound");
        };
    }

    private void showDeployResultDialog(ProcessVersionDeployResult result, int versionNo) {
        StringBuilder body = new StringBuilder();
        if (result.noActiveOffices()) {
            body.append(messageBundle.getMessage("deployResult.noActiveOffices"));
        } else {
            for (ProcessVersionDeployResult.OfficeDeployOutcome office : result.offices()) {
                if (!body.isEmpty()) {
                    body.append('\n');
                }
                body.append(formatOfficeOutcomeLine(office));
            }
        }
        if (!body.isEmpty()) {
            body.append("\n\n");
        }
        if (result.dbUpdated()) {
            body.append(messageBundle.formatMessage("deployResult.summarySuccess", versionNo));
        } else if (result.offices().stream()
                .anyMatch(o -> o.outcome() == ProcessVersionDeployResult.OfficeDeployStatus.FAILED)) {
            body.append(messageBundle.formatMessage("deployResult.summaryPartial", versionNo));
        } else {
            body.append(messageBundle.formatMessage("deployResult.summaryFailed", versionNo));
        }

        TextArea resultArea = new TextArea();
        resultArea.setReadOnly(true);
        resultArea.setWidthFull();
        resultArea.setHeight("20em");
        resultArea.setValue(body.toString());
        resultArea.addClassName("editlab-processes-view__deploy-result");

        Div content = new Div(resultArea);
        content.setWidthFull();

        dialogs.createMessageDialog()
                .withHeader(messageBundle.getMessage("deployResult.title"))
                .withContent(content)
                .withWidth("48em")
                .open();
    }

    private String formatOfficeOutcomeLine(ProcessVersionDeployResult.OfficeDeployOutcome office) {
        String name = office.officeName() != null ? office.officeName() : office.officeId().toString();
        return switch (office.outcome()) {
            case DEPLOYED -> messageBundle.formatMessage("deployResult.officeLine.deployed", name);
            case ALREADY_PRESENT -> messageBundle.formatMessage("deployResult.officeLine.alreadyPresent", name);
            case FAILED -> messageBundle.formatMessage(
                    "deployResult.officeLine.failed", name, office.message() != null ? office.message() : "");
        };
    }

    private void confirmDiscardUnsaved(Runnable onConfirm) {
        dialogs.createOptionDialog()
                .withHeader(messageBundle.getMessage("unsavedChangesConfirm.header"))
                .withText(messageBundle.getMessage("unsavedChangesConfirm.body"))
                .withActions(
                        new DialogAction(DialogAction.Type.OK)
                                .withText(messageBundle.getMessage("unsavedChangesConfirm.open"))
                                .withHandler(event -> onConfirm.run()),
                        new DialogAction(DialogAction.Type.CANCEL)
                                .withText(messageBundle.getMessage("unsavedChangesConfirm.cancel")))
                .open();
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
