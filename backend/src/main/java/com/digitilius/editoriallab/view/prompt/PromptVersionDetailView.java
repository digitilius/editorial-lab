// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.prompt;

import com.digitilius.editoriallab.entity.PromptStatus;
import com.digitilius.editoriallab.entity.PromptVersion;
import com.digitilius.editoriallab.service.PromptVersionApproveResult;
import com.digitilius.editoriallab.service.PromptVersionException;
import com.digitilius.editoriallab.service.PromptVersionService;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.component.AbstractField;
import com.vaadin.flow.router.Route;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.flowui.Dialogs;
import io.jmix.flowui.Notifications;
import io.jmix.flowui.app.inputdialog.DialogActions;
import io.jmix.flowui.app.inputdialog.DialogOutcome;
import io.jmix.flowui.component.textarea.JmixTextArea;
import io.jmix.flowui.component.textfield.TypedTextField;
import io.jmix.flowui.kit.action.ActionPerformedEvent;
import io.jmix.flowui.kit.component.button.JmixButton;
import io.jmix.flowui.view.EditedEntityContainer;
import io.jmix.flowui.view.Install;
import io.jmix.flowui.view.MessageBundle;
import io.jmix.flowui.view.StandardDetailView.BeforeSaveEvent;
import io.jmix.flowui.view.StandardDetailView;
import io.jmix.flowui.view.Subscribe;
import io.jmix.flowui.view.ViewComponent;
import io.jmix.flowui.view.ViewController;
import io.jmix.flowui.view.ViewDescriptor;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.UUID;

import static io.jmix.flowui.app.inputdialog.InputParameter.stringParameter;

@Route(value = "prompt-versions/:id", layout = MainView.class)
@ViewController(id = "editlab_PromptVersion.detail")
@ViewDescriptor(path = "prompt-version-detail-view.xml")
@EditedEntityContainer("versionDc")
public class PromptVersionDetailView extends StandardDetailView<PromptVersion> {

    @Autowired
    private PromptVersionService promptVersionService;
    @Autowired
    private DataManager dataManager;
    @Autowired
    private Dialogs dialogs;
    @Autowired
    private Notifications notifications;

    @ViewComponent
    private MessageBundle messageBundle;
    @ViewComponent
    private JmixTextArea textField;
    @ViewComponent
    private TypedTextField<String> modelField;
    @ViewComponent
    private JmixTextArea paramsField;
    @ViewComponent
    private JmixButton saveAndCloseButton;

    @Subscribe
    public void onBeforeShow(final BeforeShowEvent event) {
        applyDraftEditability(getEditedEntity().getStatus());
    }

    @Subscribe
    public void onBeforeSave(final BeforeSaveEvent event) {
        PromptVersion entity = getEditedEntity();
        if (entity.getStatus() != PromptStatus.DRAFT) {
            event.preventSave();
            return;
        }
        try {
            PromptVersion saved = promptVersionService.updateDraft(
                    entity.getId(), entity.getText(), entity.getModel(), entity.getParams());
            getViewData().getDataContext().merge(saved);
            event.preventSave();
        } catch (PromptVersionException e) {
            notifications.create(messageBundle.getMessage("workflowFailed"))
                    .withType(Notifications.Type.ERROR)
                    .show();
            event.preventSave();
        }
    }

    @Subscribe("sendToReviewAction")
    public void onSendToReviewAction(final ActionPerformedEvent event) {
        runWorkflow(() -> {
            PromptVersion entity = getEditedEntity();
            promptVersionService.updateDraft(
                    entity.getId(), entity.getText(), entity.getModel(), entity.getParams());
            promptVersionService.sendToReview(requireVersionId());
            showSuccess("sentToReview");
        });
    }

    @Subscribe("approveAction")
    public void onApproveAction(final ActionPerformedEvent event) {
        runWorkflow(() -> {
            PromptVersionApproveResult result = promptVersionService.approve(requireVersionId());
            if (result.reviewerEqualsAuthor()) {
                notifications.create(messageBundle.getMessage("reviewerEqualsAuthorWarning"))
                        .withType(Notifications.Type.WARNING)
                        .show();
            }
            showSuccess("approved");
        });
    }

    @Subscribe("rejectAction")
    public void onRejectAction(final ActionPerformedEvent event) {
        UUID versionId = requireVersionId();
        dialogs.createInputDialog(this)
                .withHeader(messageBundle.getMessage("rejectDialog.header"))
                .withParameters(
                        stringParameter("comment")
                                .withLabel(messageBundle.getMessage("rejectDialog.comment"))
                                .withRequired(true))
                .withActions(DialogActions.OK_CANCEL)
                .withCloseListener(closeEvent -> {
                    if (closeEvent.closedWith(DialogOutcome.OK)) {
                        String comment = closeEvent.getValue("comment");
                        runWorkflow(() -> {
                            promptVersionService.reject(versionId, comment);
                            showSuccess("rejected");
                        });
                    }
                })
                .open();
    }

    @Subscribe("retireAction")
    public void onRetireAction(final ActionPerformedEvent event) {
        runWorkflow(() -> {
            promptVersionService.retire(requireVersionId());
            showSuccess("retired");
        });
    }

    @Install(to = "sendToReviewAction", subject = "enabledRule")
    private boolean sendToReviewEnabled() {
        return getEditedEntity().getStatus() == PromptStatus.DRAFT;
    }

    @Install(to = "approveAction", subject = "enabledRule")
    private boolean approveEnabled() {
        return getEditedEntity().getStatus() == PromptStatus.ON_REVIEW;
    }

    @Install(to = "rejectAction", subject = "enabledRule")
    private boolean rejectEnabled() {
        return getEditedEntity().getStatus() == PromptStatus.ON_REVIEW;
    }

    @Install(to = "retireAction", subject = "enabledRule")
    private boolean retireEnabled() {
        return getEditedEntity().getStatus() == PromptStatus.APPROVED;
    }

    private void runWorkflow(Runnable action) {
        try {
            action.run();
            reloadVersion();
        } catch (PromptVersionException e) {
            notifications.create(messageBundle.getMessage("workflowFailed"))
                    .withType(Notifications.Type.ERROR)
                    .show();
        }
    }

    private UUID requireVersionId() {
        UUID id = getEditedEntity().getId();
        if (id == null) {
            throw new IllegalStateException("Version id is required");
        }
        return id;
    }

    private void reloadVersion() {
        PromptVersion fresh = dataManager.load(PromptVersion.class)
                .id(requireVersionId())
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE)
                        .add("prompt", FetchPlan.BASE)
                        .add("author", FetchPlan.BASE)
                        .add("reviewer", FetchPlan.BASE))
                .one();
        getViewData().getDataContext().merge(fresh);
        applyDraftEditability(fresh.getStatus());
    }

    private void applyDraftEditability(PromptStatus status) {
        boolean draft = status == PromptStatus.DRAFT;
        setFieldReadOnly(textField, !draft);
        setFieldReadOnly(modelField, !draft);
        setFieldReadOnly(paramsField, !draft);
        if (saveAndCloseButton != null) {
            saveAndCloseButton.setVisible(draft);
        }
    }

    private static void setFieldReadOnly(AbstractField<?, ?> field, boolean readOnly) {
        field.setReadOnly(readOnly);
    }

    private void showSuccess(String messageKey) {
        notifications.create(messageBundle.getMessage(messageKey)).show();
    }
}