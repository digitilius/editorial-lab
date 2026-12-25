// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.process;

import com.digitilius.editoriallab.entity.ProcessDefinition;
import com.digitilius.editoriallab.entity.ProcessVersion;
import com.digitilius.editoriallab.entity.ProcessVersionStatus;
import com.digitilius.editoriallab.process.ArticleCycleProcess;
import com.digitilius.editoriallab.process.validation.ProcessBpmnValidatorRegistry;
import com.digitilius.editoriallab.service.ProcessVersionDeployException;
import com.digitilius.editoriallab.service.ProcessVersionDeployResult;
import com.digitilius.editoriallab.service.ProcessVersionDeployService;
import com.digitilius.editoriallab.service.ProcessVersionException;
import com.digitilius.editoriallab.service.ProcessVersionService;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.applayout.AppLayout;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.router.RouteParam;
import com.vaadin.flow.router.RouteParameters;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.Messages;
import io.jmix.flowui.Dialogs;
import io.jmix.flowui.Notifications;
import io.jmix.flowui.ViewNavigators;
import io.jmix.flowui.action.DialogAction;
import io.jmix.flowui.app.inputdialog.DialogActions;
import io.jmix.flowui.app.inputdialog.DialogOutcome;
import io.jmix.flowui.kit.action.ActionPerformedEvent;
import io.jmix.flowui.view.Install;
import io.jmix.flowui.view.MessageBundle;
import io.jmix.flowui.view.StandardView;
import io.jmix.flowui.view.Subscribe;
import io.jmix.flowui.view.ViewComponent;
import io.jmix.flowui.view.ViewController;
import io.jmix.flowui.view.ViewDescriptor;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static io.jmix.flowui.app.inputdialog.InputParameter.stringParameter;

@Route(value = "processes/:versionId/edit", layout = MainView.class)
@ViewController(id = "editlab_ProcessBpmnEditor")
@ViewDescriptor(path = "process-bpmn-editor-view.xml")
public class ProcessBpmnEditorView extends StandardView implements BeforeEnterObserver {

    @Autowired
    private DataManager dataManager;

    @Autowired
    private Messages messages;

    @Autowired
    private ProcessBpmnValidatorRegistry bpmnValidatorRegistry;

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
    private VerticalLayout editorBox;

    @ViewComponent
    private HorizontalLayout diagramToolbarBox;

    @ViewComponent
    private Span processTitleSpan;

    @ViewComponent
    private Span statusBadgeSpan;

    @ViewComponent
    private io.jmix.flowui.kit.action.Action saveDraftAction;

    @ViewComponent
    private io.jmix.flowui.kit.action.Action diffPreviousAction;

    @ViewComponent
    private io.jmix.flowui.kit.action.Action diffClasspathAction;

    @ViewComponent
    private io.jmix.flowui.kit.action.Action deployVersionAction;

    @ViewComponent
    private io.jmix.flowui.kit.action.Action togglePropertiesPanelAction;

    @ViewComponent
    private io.jmix.flowui.kit.component.button.JmixButton togglePropertiesPanelButton;

    private FlowableBpmnEditorComponent editor;
    private ProcessVersion loadedVersion;
    private UUID loadedVersionId;
    private Boolean drawerOpenedBeforeEditor;

    @Subscribe
    public void onInit(final InitEvent event) {
        editor = new FlowableBpmnEditorComponent(
                messages, bpmnValidatorRegistry, FlowableBpmnEditorComponent.EditorChrome.DEDICATED_SCREEN);
        editor.setSizeFull();
        editorBox.add(editor);

        HorizontalLayout diagramToolbar = editor.getDiagramToolbar();
        diagramToolbar.setWidth(null);
        diagramToolbar.setFlexGrow(1, diagramToolbar.getChildren()
                .filter(child -> child instanceof Span)
                .findFirst()
                .orElse(diagramToolbar));
        diagramToolbarBox.add(diagramToolbar);

        addDetachListener(detachEvent -> restoreDrawerIfNeeded());

        refreshTogglePropertiesLabel();

        if (loadedVersionId != null) {
            openLoadedVersion();
        }
    }

    @Override
    public void beforeEnter(BeforeEnterEvent event) {
        Optional<String> versionParam = event.getRouteParameters().get("versionId");
        if (versionParam.isEmpty() || versionParam.get().isBlank()) {
            notifyVersionNotFound();
            event.rerouteTo(ProcessesView.class);
            return;
        }
        UUID versionId;
        try {
            versionId = UUID.fromString(versionParam.get());
        } catch (IllegalArgumentException invalid) {
            notifyVersionNotFound();
            event.rerouteTo(ProcessesView.class);
            return;
        }

        Optional<ProcessVersion> versionOptional = dataManager.load(ProcessVersion.class)
                .id(versionId)
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE).add("definition", FetchPlan.BASE))
                .optional();
        if (versionOptional.isEmpty()) {
            notifyVersionNotFound();
            event.rerouteTo(ProcessesView.class);
            return;
        }

        if (Objects.equals(loadedVersionId, versionId) && loadedVersion != null) {
            return;
        }

        loadedVersion = versionOptional.get();
        loadedVersionId = versionId;
        openLoadedVersion();
    }

    @Subscribe
    public void onReady(final ReadyEvent event) {
        collapseDrawer();
    }

    @Subscribe("backToListAction")
    public void onBackToListAction(final ActionPerformedEvent event) {
        if (editor != null && editor.isDirty()) {
            confirmDiscardUnsaved(this::navigateToList);
        } else {
            navigateToList();
        }
    }

    @Subscribe("saveDraftAction")
    public void onSaveDraftAction(final ActionPerformedEvent event) {
        if (loadedVersion == null || loadedVersion.getDefinition() == null) {
            return;
        }
        UUID definitionId = loadedVersion.getDefinition().getId();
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

    @Subscribe("validateAction")
    public void onValidateAction(final ActionPerformedEvent event) {
        if (editor != null) {
            editor.runValidation();
        }
    }

    @Subscribe("diffPreviousAction")
    public void onDiffPreviousAction(final ActionPerformedEvent event) {
        if (loadedVersionId == null) {
            return;
        }
        String diffText = processVersionService.diffWithPrevious(loadedVersionId);
        ProcessVersionUiSupport.showDiffDialog(
                dialogs, messageBundle.getMessage("diffDialog.title.previous"), diffText);
    }

    @Subscribe("deployVersionAction")
    public void onDeployVersionAction(final ActionPerformedEvent event) {
        if (loadedVersion == null) {
            return;
        }
        int versionNo = loadedVersion.getVersionNo();
        dialogs.createOptionDialog()
                .withHeader(messageBundle.getMessage("deployConfirm.header"))
                .withText(messageBundle.formatMessage("deployConfirm.body", versionNo))
                .withActions(
                        new DialogAction(DialogAction.Type.OK)
                                .withText(messageBundle.getMessage("deployVersionAction.text"))
                                .withHandler(ignored -> runDeploy(loadedVersionId, versionNo)),
                        new DialogAction(DialogAction.Type.CANCEL)
                                .withText(messageBundle.getMessage("unsavedChangesConfirm.cancel")))
                .open();
    }

    @Subscribe("diffClasspathAction")
    public void onDiffClasspathAction(final ActionPerformedEvent event) {
        if (loadedVersionId == null) {
            return;
        }
        String persistedXml = processVersionService.loadBpmnXml(loadedVersionId);
        String diffText = processVersionService.diffWithClasspathSeed(persistedXml);
        ProcessVersionUiSupport.showDiffDialog(
                dialogs, messageBundle.getMessage("diffDialog.title.classpath"), diffText);
    }

    @Subscribe("togglePropertiesPanelAction")
    public void onTogglePropertiesPanelAction(final ActionPerformedEvent event) {
        if (editor == null) {
            return;
        }
        editor.setPropertiesPanelVisible(!editor.isPropertiesPanelVisible());
        refreshTogglePropertiesLabel();
    }

    @Install(to = "diffPreviousAction", subject = "enabledRule")
    private boolean diffPreviousEnabled() {
        return loadedVersionId != null;
    }

    @Install(to = "diffClasspathAction", subject = "enabledRule")
    private boolean diffClasspathEnabled() {
        return loadedVersion != null
                && loadedVersion.getDefinition() != null
                && ArticleCycleProcess.PROCESS_KEY.equals(loadedVersion.getDefinition().getKey());
    }

    @Install(to = "saveDraftAction", subject = "enabledRule")
    private boolean saveDraftEnabled() {
        return loadedVersion != null && loadedVersion.getDefinition() != null;
    }

    @Install(to = "deployVersionAction", subject = "enabledRule")
    private boolean deployVersionEnabled() {
        if (loadedVersion == null) {
            return false;
        }
        ProcessVersionStatus status = loadedVersion.getStatus();
        return status == ProcessVersionStatus.VALIDATED || status == ProcessVersionStatus.DEPLOYED;
    }

    private void openLoadedVersion() {
        if (loadedVersionId == null) {
            return;
        }
        String xml = processVersionService.loadBpmnXml(loadedVersionId);
        if (editor != null) {
            if (loadedVersion != null && loadedVersion.getDefinition() != null) {
                editor.setProcessKey(loadedVersion.getDefinition().getKey());
            }
            editor.setXml(xml);
            editor.runValidation();
        }
        refreshToolbarHeader();
        refreshVersionActions();
    }

    private void refreshToolbarHeader() {
        if (loadedVersion == null) {
            processTitleSpan.setText("");
            statusBadgeSpan.setText("");
            statusBadgeSpan.removeClassName("editlab-process-bpmn-editor-view__status-badge--deployed");
            return;
        }
        ProcessDefinition definition = loadedVersion.getDefinition();
        String definitionLabel = definition != null && definition.getName() != null
                ? definition.getName()
                : (definition != null ? definition.getKey() : "");
        processTitleSpan.setText(messageBundle.formatMessage(
                "processBpmnEditor.header", definitionLabel, loadedVersion.getVersionNo()));

        String statusLabel = messages.getMessage(ProcessVersionStatus.class, loadedVersion.getStatus().name());
        statusBadgeSpan.setText(statusLabel);
        statusBadgeSpan.addClassName("editlab-process-bpmn-editor-view__status-badge");
        statusBadgeSpan.removeClassName("editlab-process-bpmn-editor-view__status-badge--deployed");
        if (loadedVersion.getStatus() == ProcessVersionStatus.DEPLOYED) {
            statusBadgeSpan.addClassName("editlab-process-bpmn-editor-view__status-badge--deployed");
        }
    }

    private void refreshVersionActions() {
        saveDraftAction.refreshState();
        diffPreviousAction.refreshState();
        diffClasspathAction.refreshState();
        deployVersionAction.refreshState();
        refreshTogglePropertiesLabel();
    }

    private void refreshTogglePropertiesLabel() {
        if (togglePropertiesPanelButton == null) {
            return;
        }
        String label = editor != null && editor.isPropertiesPanelVisible()
                ? messageBundle.getMessage("togglePropertiesPanelAction.hide")
                : messageBundle.getMessage("togglePropertiesPanelAction.text");
        togglePropertiesPanelButton.setText(label);
    }

    private void runSaveOnEditorXml(UUID definitionId, String comment) {
        if (editor == null) {
            return;
        }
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
                loadedVersion = dataManager.load(ProcessVersion.class)
                        .id(saved.getId())
                        .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE).add("definition", FetchPlan.BASE))
                        .one();

                editor.setXml(saved.getBpmnXml());
                editor.runValidation();
                refreshToolbarHeader();
                refreshVersionActions();
                replaceEditorUrl(saved.getId());
            } catch (ProcessVersionException exception) {
                notifications.create(ProcessVersionUiSupport.resolveErrorMessage(exception, messageBundle))
                        .withType(Notifications.Type.ERROR)
                        .show();
            }
        }));
    }

    private void replaceEditorUrl(UUID versionId) {
        // Keep the path prefix before "processes/" so a servlet context path (if any) is preserved.
        getUI().ifPresent(ui -> ui.getPage().executeJs(
                "const path = window.location.pathname;"
                        + "const marker = 'processes/';"
                        + "const idx = path.lastIndexOf(marker);"
                        + "if (idx >= 0) {"
                        + "  const next = path.substring(0, idx + marker.length) + $0 + '/edit';"
                        + "  window.history.replaceState(window.history.state, '',"
                        + "      next + window.location.search + window.location.hash);"
                        + "}",
                versionId.toString()));
    }

    private void runDeploy(UUID versionId, int versionNo) {
        try {
            ProcessVersionDeployResult result = processVersionDeployService.deployVersion(versionId);
            ProcessVersionUiSupport.showDeployResultDialog(dialogs, messageBundle, result, versionNo);
            if (result.dbUpdated()) {
                notifications.create(messageBundle.formatMessage("deploySuccess", versionNo)).show();
                loadedVersion = dataManager.load(ProcessVersion.class)
                        .id(versionId)
                        .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE).add("definition", FetchPlan.BASE))
                        .one();
                refreshToolbarHeader();
                refreshVersionActions();
            }
        } catch (ProcessVersionDeployException exception) {
            notifications.create(ProcessVersionUiSupport.resolveDeployErrorMessage(exception, messageBundle))
                    .withType(Notifications.Type.ERROR)
                    .show();
        }
    }

    private void confirmDiscardUnsaved(Runnable onConfirm) {
        dialogs.createOptionDialog()
                .withHeader(messageBundle.getMessage("unsavedChangesConfirm.header"))
                .withText(messageBundle.getMessage("unsavedChangesConfirm.leave.body"))
                .withActions(
                        new DialogAction(DialogAction.Type.OK)
                                .withText(messageBundle.getMessage("unsavedChangesConfirm.open"))
                                .withHandler(event -> onConfirm.run()),
                        new DialogAction(DialogAction.Type.CANCEL)
                                .withText(messageBundle.getMessage("unsavedChangesConfirm.cancel")))
                .open();
    }

    private void navigateToList() {
        viewNavigators.view(this, ProcessesView.class).navigate();
    }

    private void notifyVersionNotFound() {
        notifications.create(messageBundle.getMessage("versionNotFound.notification"))
                .withType(Notifications.Type.ERROR)
                .show();
    }

    private void collapseDrawer() {
        findMainView().ifPresent(mainView -> {
            if (mainView.getContent() instanceof AppLayout appLayout) {
                if (drawerOpenedBeforeEditor == null) {
                    drawerOpenedBeforeEditor = appLayout.isDrawerOpened();
                }
                appLayout.setDrawerOpened(false);
            }
        });
    }

    private void restoreDrawerIfNeeded() {
        if (drawerOpenedBeforeEditor == null) {
            return;
        }
        boolean restore = drawerOpenedBeforeEditor;
        drawerOpenedBeforeEditor = null;
        findMainView().ifPresent(mainView -> {
            if (mainView.getContent() instanceof AppLayout appLayout) {
                appLayout.setDrawerOpened(restore);
            }
        });
    }

    private Optional<MainView> findMainView() {
        Component current = this;
        while (current != null) {
            if (current instanceof MainView mainView) {
                return Optional.of(mainView);
            }
            current = current.getParent().orElse(null);
        }
        return Optional.empty();
    }
}