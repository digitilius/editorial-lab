// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.checkrun;

import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckRunStatus;
import com.digitilius.editoriallab.service.CheckRunAdminOperationResult;
import com.digitilius.editoriallab.service.CheckRunAdminService;
import com.digitilius.editoriallab.service.QueueJobRow;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.data.selection.SelectionEvent;
import com.vaadin.flow.router.Route;
import io.jmix.core.Metadata;
import io.jmix.core.entity.KeyValueEntity;
import io.jmix.flowui.Notifications;
import io.jmix.flowui.component.grid.DataGrid;
import io.jmix.flowui.kit.action.ActionPerformedEvent;
import io.jmix.flowui.model.CollectionLoader;
import io.jmix.flowui.model.KeyValueCollectionContainer;
import io.jmix.flowui.view.Install;
import io.jmix.flowui.view.MessageBundle;
import io.jmix.flowui.view.StandardView;
import io.jmix.flowui.view.Subscribe;
import io.jmix.flowui.view.ViewComponent;
import io.jmix.flowui.view.ViewController;
import io.jmix.flowui.view.ViewDescriptor;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;

@Route(value = "check-runs", layout = MainView.class)
@ViewController(id = "editlab_CheckRun.list")
@ViewDescriptor(path = "check-run-list-view.xml")
public class CheckRunListView extends StandardView {

    @Autowired
    private CheckRunAdminService checkRunAdminService;

    @Autowired
    private Metadata metadata;

    @Autowired
    private Notifications notifications;

    @ViewComponent
    private MessageBundle messageBundle;

    @ViewComponent
    private CollectionLoader<CheckRun> runsDl;

    @ViewComponent
    private KeyValueCollectionContainer queueJobsDc;

    @ViewComponent
    private DataGrid<CheckRun> runsDataGrid;

    @ViewComponent
    private DataGrid<KeyValueEntity> queueJobsDataGrid;

    @Subscribe
    public void onInit(final InitEvent event) {
        refreshQueueJobs();
    }

    @Subscribe("refreshRunsAction")
    public void onRefreshRunsAction(final ActionPerformedEvent event) {
        runsDl.load();
    }

    @Subscribe("refreshQueueAction")
    public void onRefreshQueueAction(final ActionPerformedEvent event) {
        refreshQueueJobs();
    }

    @Subscribe("runsDataGrid.retryRunAction")
    public void onRunsDataGridRetryRunAction(final ActionPerformedEvent event) {
        CheckRun selected = runsDataGrid.getSingleSelectedItem();
        if (selected == null || selected.getId() == null) {
            return;
        }
        showRetryRunResult(checkRunAdminService.retryRun(selected.getId()));
        runsDl.load();
        refreshQueueJobs();
    }

    @Subscribe("queueJobsDataGrid.retryQueueJobAction")
    public void onQueueJobsDataGridRetryQueueJobAction(final ActionPerformedEvent event) {
        KeyValueEntity selected = queueJobsDataGrid.getSingleSelectedItem();
        if (selected == null) {
            return;
        }
        String taskName = selected.getValue("taskName");
        String taskInstance = selected.getValue("taskInstance");
        if (taskName == null || taskInstance == null) {
            return;
        }
        showRetryQueueResult(checkRunAdminService.retryQueueJob(taskName, taskInstance));
        refreshQueueJobs();
    }

    @Subscribe("runsDataGrid")
    public void onRunsDataGridSelection(final SelectionEvent<DataGrid<CheckRun>, CheckRun> event) {
        runsDataGrid.getAction("retryRunAction").refreshState();
    }

    @Subscribe("queueJobsDataGrid")
    public void onQueueJobsDataGridSelection(final SelectionEvent<DataGrid<KeyValueEntity>, KeyValueEntity> event) {
        queueJobsDataGrid.getAction("retryQueueJobAction").refreshState();
    }

    @Install(to = "runsDataGrid.retryRunAction", subject = "enabledRule")
    private boolean retryRunActionEnabledRule() {
        CheckRun selected = runsDataGrid.getSingleSelectedItem();
        return selected != null && selected.getStatus() == CheckRunStatus.FAILED;
    }

    @Install(to = "queueJobsDataGrid.retryQueueJobAction", subject = "enabledRule")
    private boolean retryQueueJobActionEnabledRule() {
        KeyValueEntity selected = queueJobsDataGrid.getSingleSelectedItem();
        if (selected == null) {
            return false;
        }
        Boolean picked = selected.getValue("picked");
        if (Boolean.TRUE.equals(picked)) {
            return false;
        }
        Integer consecutiveFailures = selected.getValue("consecutiveFailures");
        Object lastFailure = selected.getValue("lastFailure");
        return (consecutiveFailures != null && consecutiveFailures > 0) || lastFailure != null;
    }

    private void refreshQueueJobs() {
        List<QueueJobRow> rows = checkRunAdminService.listQueueJobs();
        List<KeyValueEntity> items = new ArrayList<>(rows.size());
        for (QueueJobRow row : rows) {
            KeyValueEntity item = metadata.create(KeyValueEntity.class);
            item.setValue("taskName", row.taskName());
            item.setValue("taskInstance", row.taskInstance());
            item.setValue("executionTime", row.executionTime());
            item.setValue("picked", row.picked());
            item.setValue("pickedBy", row.pickedBy());
            item.setValue("consecutiveFailures", row.consecutiveFailures());
            item.setValue("lastFailure", row.lastFailure());
            item.setValue("lastHeartbeat", row.lastHeartbeat());
            items.add(item);
        }
        queueJobsDc.setItems(items);
    }

    private void showRetryRunResult(CheckRunAdminOperationResult result) {
        Notifications.Type type = switch (result) {
            case SUCCESS -> Notifications.Type.SUCCESS;
            case SCHEDULER_DISABLED -> Notifications.Type.WARNING;
            case RUN_NOT_FAILED, RUN_NOT_FOUND, NOTHING_TO_RETRY -> Notifications.Type.ERROR;
            default -> Notifications.Type.ERROR;
        };
        String messageKey = switch (result) {
            case SUCCESS -> "retryRun.success";
            case RUN_NOT_FAILED -> "retryRun.notFailed";
            case RUN_NOT_FOUND -> "retryRun.notFound";
            case NOTHING_TO_RETRY -> "retryRun.nothingToRetry";
            case SCHEDULER_DISABLED -> "retryRun.schedulerDisabled";
            default -> "retryRun.notFailed";
        };
        notifications.create(messageBundle.getMessage(messageKey)).withType(type).show();
    }

    private void showRetryQueueResult(CheckRunAdminOperationResult result) {
        Notifications.Type type = result == CheckRunAdminOperationResult.SUCCESS
                ? Notifications.Type.SUCCESS
                : Notifications.Type.ERROR;
        String messageKey = switch (result) {
            case SUCCESS -> "retryQueue.success";
            case QUEUE_JOB_PICKED -> "retryQueue.picked";
            case QUEUE_JOB_NOT_RETRYABLE -> "retryQueue.notRetryable";
            case QUEUE_JOB_NOT_FOUND -> "retryQueue.notFound";
            default -> "retryQueue.notRetryable";
        };
        notifications.create(messageBundle.getMessage(messageKey)).withType(type).show();
    }
}
