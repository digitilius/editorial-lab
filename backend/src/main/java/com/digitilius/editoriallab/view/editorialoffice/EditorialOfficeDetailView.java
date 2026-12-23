// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.editorialoffice;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EditorialOfficeStatus;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.UsageRecord;
import com.digitilius.editoriallab.security.AdminPrincipalAccess;
import com.digitilius.editoriallab.service.UsageMonthlyTotalsService;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.html.NativeLabel;
import com.vaadin.flow.router.Route;
import io.jmix.core.DataManager;
import io.jmix.core.EntityStates;
import io.jmix.core.LoadContext;
import io.jmix.core.querycondition.PropertyCondition;
import io.jmix.flowui.Notifications;
import io.jmix.flowui.kit.action.ActionPerformedEvent;
import io.jmix.flowui.model.CollectionLoader;
import io.jmix.flowui.model.InstanceContainer;
import io.jmix.flowui.model.KeyValueCollectionContainer;
import io.jmix.flowui.view.*;
import io.jmix.flowui.view.StandardDetailView.BeforeSaveEvent;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

@Route(value = "editorial-offices/:id", layout = MainView.class)
@ViewController(id = "editlab_EditorialOffice.detail")
@ViewDescriptor(path = "editorial-office-detail-view.xml")
@EditedEntityContainer("officeDc")
public class EditorialOfficeDetailView extends StandardDetailView<EditorialOffice> {

    @Autowired
    private DataManager dataManager;
    @Autowired
    private EntityStates entityStates;
    @Autowired
    private Notifications notifications;
    @Autowired
    private AdminPrincipalAccess adminPrincipalAccess;
    @Autowired
    private UsageMonthlyTotalsService usageMonthlyTotalsService;

    @ViewComponent
    private MessageBundle messageBundle;
    @ViewComponent
    private InstanceContainer<OfficeSettings> settingsDc;
    @ViewComponent
    private Checkbox llmTraceEnabledField;
    @ViewComponent
    private CollectionLoader<UsageRecord> usageRecordsDl;
    @ViewComponent
    private KeyValueCollectionContainer monthlyTotalsDc;
    @ViewComponent
    private NativeLabel currentMonthUsageLabel;

    private boolean truncationWarningShown;

    @Subscribe
    public void onInit(final InitEvent event) {
        usageRecordsDl.addPostLoadListener(loadEvent -> refreshUsageAggregates());
    }

    @Install(to = "settingsDl", target = Target.DATA_LOADER)
    private List<OfficeSettings> settingsDlLoadDelegate(LoadContext<OfficeSettings> loadContext) {
        EditorialOffice office = getEditedEntity();
        UUID officeId = office.getId();
        if (officeId == null) {
            return List.of();
        }
        List<OfficeSettings> loaded = dataManager.load(OfficeSettings.class)
                .query("select s from editlab_OfficeSettings s where s.office.id = :officeId")
                .parameter("officeId", officeId)
                .list();
        if (loaded.isEmpty()) {
            OfficeSettings created = dataManager.create(OfficeSettings.class);
            created.setOffice(office);
            return List.of(created);
        }
        return loaded;
    }

    @Subscribe
    public void onBeforeShow(final BeforeShowEvent event) {
        if (!entityStates.isNew(getEditedEntity())) {
            getViewData().loadAll();
        } else {
            refreshUsageAggregates();
        }
        llmTraceEnabledField.setReadOnly(!adminPrincipalAccess.isAdminOrSystem());
    }

    @Subscribe(id = "officeDc", target = Target.DATA_CONTAINER)
    public void onOfficeDcItemPropertyChange(final InstanceContainer.ItemPropertyChangeEvent<EditorialOffice> event) {
        if ("monthlyLimitRub".equals(event.getProperty())) {
            refreshCurrentMonthUsageLabel();
        }
    }

    @Subscribe("suspendAction")
    public void onSuspendAction(final ActionPerformedEvent event) {
        EditorialOffice office = getEditedEntity();
        if (office.getStatus() == EditorialOfficeStatus.SUSPENDED) {
            return;
        }
        office.setStatus(EditorialOfficeStatus.SUSPENDED);
        dataManager.save(office);
        notifications.create(messageBundle.getMessage("officeSuspended")).show();
    }

    @Install(to = "suspendAction", subject = "enabledRule")
    private boolean suspendActionEnabledRule() {
        return getEditedEntity().getStatus() != EditorialOfficeStatus.SUSPENDED;
    }

    @Install(to = "membershipsDataGrid.createAction", subject = "initializer")
    private void membershipsDataGridCreateInitializer(Membership membership) {
        membership.setOffice(getEditedEntity());
    }

    @Subscribe
    public void onBeforeSave(final BeforeSaveEvent event) {
        OfficeSettings settings = settingsDc.getItemOrNull();
        if (settings != null) {
            if (settings.getOffice() == null) {
                settings.setOffice(getEditedEntity());
            }
            event.getDataContext().merge(settings);
        }
    }

    private void refreshUsageAggregates() {
        if (entityStates.isNew(getEditedEntity())) {
            monthlyTotalsDc.setItems(List.of());
            currentMonthUsageLabel.setText("");
            return;
        }
        UUID officeId = getEditedEntity().getId();
        PropertyCondition condition = PropertyCondition.equal("office.id", officeId);
        UsageMonthlyTotalsService.MonthlyTotalsResult result =
                usageMonthlyTotalsService.computeMonthlyTotals(condition);
        monthlyTotalsDc.setItems(result.rows());
        if (result.truncated()) {
            if (!truncationWarningShown) {
                notifications.create(messageBundle.getMessage("monthlyTotals.truncated"))
                        .withType(Notifications.Type.WARNING)
                        .show();
                truncationWarningShown = true;
            }
        } else {
            truncationWarningShown = false;
        }
        refreshCurrentMonthUsageLabel();
    }

    private void refreshCurrentMonthUsageLabel() {
        if (entityStates.isNew(getEditedEntity())) {
            currentMonthUsageLabel.setText("");
            return;
        }
        YearMonth current = YearMonth.now(UsageMonthlyTotalsService.USAGE_REPORT_ZONE);
        BigDecimal monthCost = monthlyTotalsDc.getItems().stream()
                .filter(row -> current.toString().equals(row.getValue("month")))
                .map(row -> (BigDecimal) row.getValue("costRub"))
                .findFirst()
                .orElse(BigDecimal.ZERO);
        String costText = monthCost.setScale(2, RoundingMode.HALF_UP).toPlainString();
        BigDecimal limit = getEditedEntity().getMonthlyLimitRub();
        if (limit == null) {
            currentMonthUsageLabel.setText(
                    messageBundle.formatMessage("currentMonthUsage.noLimit", costText));
        } else {
            String limitText = limit.setScale(2, RoundingMode.HALF_UP).toPlainString();
            currentMonthUsageLabel.setText(
                    messageBundle.formatMessage("currentMonthUsage.withLimit", costText, limitText));
        }
    }
}
