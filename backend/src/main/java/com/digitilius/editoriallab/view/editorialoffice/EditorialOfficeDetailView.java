// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.editorialoffice;

import com.digitilius.editoriallab.api.mapper.ApiMapperSupport;
import com.digitilius.editoriallab.checks.typography.TypographyRulesConfig;
import com.digitilius.editoriallab.checks.typography.TypographyRulesConfigParser;
import com.digitilius.editoriallab.checks.typography.TypographyRulesConfigWriter;
import com.digitilius.editoriallab.checks.wave.CheckWaveDefaults;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.DictionaryKind;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EditorialOfficeStatus;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.Styleguide;
import com.digitilius.editoriallab.entity.UsageRecord;
import com.digitilius.editoriallab.security.AdminPrincipalAccess;
import com.digitilius.editoriallab.service.UsageMonthlyTotalsService;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.component.checkbox.Checkbox;
import io.jmix.flowui.component.checkboxgroup.JmixCheckboxGroup;
import com.vaadin.flow.component.html.NativeLabel;
import com.vaadin.flow.data.provider.Query;
import com.vaadin.flow.router.Route;
import io.jmix.core.DataManager;
import io.jmix.core.EntityStates;
import io.jmix.core.FetchPlan;
import io.jmix.core.Messages;
import io.jmix.core.querycondition.PropertyCondition;
import io.jmix.flowui.Notifications;
import io.jmix.flowui.kit.action.ActionPerformedEvent;
import io.jmix.flowui.model.CollectionLoader;
import io.jmix.flowui.model.InstanceContainer;
import io.jmix.flowui.model.KeyValueCollectionContainer;
import io.jmix.flowui.view.*;
import io.jmix.flowui.view.StandardDetailView.BeforeSaveEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Route(value = "editorial-offices/:id", layout = MainView.class)
@ViewController(id = "editlab_EditorialOffice.detail")
@ViewDescriptor(path = "editorial-office-detail-view.xml")
@EditedEntityContainer("officeDc")
public class EditorialOfficeDetailView extends StandardDetailView<EditorialOffice> {

    private static final Logger log = LoggerFactory.getLogger(EditorialOfficeDetailView.class);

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
    @Autowired
    private Messages messages;

    @ViewComponent
    private MessageBundle messageBundle;
    @ViewComponent
    private InstanceContainer<OfficeSettings> settingsDc;
    @ViewComponent
    private Checkbox llmTraceEnabledField;
    @ViewComponent
    private Checkbox typographyQuotesField;
    @ViewComponent
    private Checkbox typographyDashField;
    @ViewComponent
    private Checkbox typographyNbspField;
    @ViewComponent
    private JmixCheckboxGroup<CheckType> enabledChecksGroup;
    @ViewComponent
    private CollectionLoader<UsageRecord> usageRecordsDl;
    @ViewComponent
    private KeyValueCollectionContainer monthlyTotalsDc;
    @ViewComponent
    private NativeLabel currentMonthUsageLabel;

    private boolean truncationWarningShown;
    private String initialEnabledChecksRaw;
    private String initialTypographyRulesRaw;
    private Set<CheckType> initialEnabledChecksDisplay = Set.of();
    private TypographyRulesConfig initialTypographyDisplay =
            new TypographyRulesConfig(true, true, true);
    private boolean settingsUiInitialized;

    @Subscribe
    public void onInit(final InitEvent event) {
        usageRecordsDl.addPostLoadListener(loadEvent -> refreshUsageAggregates());
        enabledChecksGroup.setItems(CheckType.class);
        enabledChecksGroup.setItemLabelGenerator(
                type -> messages.getMessage("com.digitilius.editoriallab.entity/CheckType." + type.name()));
    }

    /**
     * Loads the office settings row, or creates a transient one with defaults when the office is new
     * or has no settings yet. Done explicitly instead of through {@code settingsDl}: an instance loader
     * without entity id and without query skips loading (and its delegate) entirely.
     */
    private void loadSettings() {
        EditorialOffice office = getEditedEntity();
        OfficeSettings settings = null;
        if (office.getId() != null && !entityStates.isNew(office)) {
            settings = dataManager.load(OfficeSettings.class)
                    .query("select s from editlab_OfficeSettings s where s.office.id = :officeId")
                    .parameter("officeId", office.getId())
                    .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE)
                            .add("styleguide", FetchPlan.BASE)
                            .add("styleguides", FetchPlan.BASE)
                            .add("glossary", FetchPlan.BASE)
                            .add("dictionaries", FetchPlan.BASE))
                    .optional()
                    .orElse(null);
        }
        if (settings == null) {
            settings = dataManager.create(OfficeSettings.class);
            settings.setOffice(office);
            settings.setLlmTraceEnabled(false);
        }
        settingsDc.setItem(settings);
    }

    @Subscribe
    public void onBeforeShow(final BeforeShowEvent event) {
        getViewData().loadAll();
        loadSettings();
        syncSettingsUiFromEntity();
        llmTraceEnabledField.setReadOnly(!adminPrincipalAccess.isAdminOrSystem());
        if (entityStates.isNew(getEditedEntity())) {
            refreshUsageAggregates();
        }
    }

    @Subscribe(id = "settingsDc", target = Target.DATA_CONTAINER)
    public void onSettingsDcItemChange(final InstanceContainer.ItemChangeEvent<OfficeSettings> event) {
        if (event.getItem() != null) {
            syncSettingsUiFromEntity();
        }
    }

    @Subscribe(id = "officeDc", target = Target.DATA_CONTAINER)
    public void onOfficeDcItemPropertyChange(final InstanceContainer.ItemPropertyChangeEvent<EditorialOffice> event) {
        if ("monthlyLimitRub".equals(event.getProperty())) {
            refreshCurrentMonthUsageLabel();
        }
    }

    @Subscribe
    public void onValidation(final ValidationEvent event) {
        Collection<CheckType> selected = effectiveEnabledChecksSelection();
        if (selected.isEmpty()) {
            event.getErrors().add(messageBundle.getMessage("enabledChecks.required"));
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
            applySettingsUiToEntity(settings);
            if (shouldPersistSettings(settings)) {
                event.getDataContext().merge(settings);
            }
        }
    }

    private boolean shouldPersistSettings(OfficeSettings settings) {
        if (!settingsUiInitialized) {
            return false;
        }
        boolean storedEnabledBlank = initialEnabledChecksRaw == null || initialEnabledChecksRaw.isBlank();
        boolean storedTypographyBlank = initialTypographyRulesRaw == null || initialTypographyRulesRaw.isBlank();
        boolean enabledAtDefault = effectiveEnabledChecksSelection()
                .equals(new LinkedHashSet<>(CheckWaveDefaults.MVP_ENABLED_WHEN_UNSET));
        TypographyRulesConfig currentTypography = new TypographyRulesConfig(
                Boolean.TRUE.equals(typographyQuotesField.getValue()),
                Boolean.TRUE.equals(typographyDashField.getValue()),
                Boolean.TRUE.equals(typographyNbspField.getValue()));
        boolean typographyAtDefault = currentTypography.equals(new TypographyRulesConfig(true, true, true));
        return !(entityStates.isNew(settings)
                && storedEnabledBlank
                && storedTypographyBlank
                && enabledAtDefault
                && typographyAtDefault
                && !Boolean.TRUE.equals(settings.getLlmTraceEnabled())
                && settings.getStyleguide() == null
                && (settings.getStyleguides() == null || settings.getStyleguides().isEmpty())
                && settings.getGlossary() == null
                && (settings.getDictionaries() == null || settings.getDictionaries().isEmpty()));
    }

    @Install(to = "styleguidesField", subject = "itemsFetchCallback")
    private Stream<Styleguide> styleguidesFieldItemsFetchCallback(Query<Styleguide, String> query) {
        EditorialOffice office = getEditedEntity();
        boolean officePersisted = office.getId() != null && !entityStates.isNew(office);
        String filter = query.getFilter().orElse("");
        String search = "%" + filter + "%";
        List<Styleguide> items;
        if (officePersisted) {
            items = dataManager.load(Styleguide.class)
                    .query("""
                            select sg from editlab_Styleguide sg
                            where (sg.office is null or sg.office = :office)
                              and (sg.active is null or sg.active = true)
                              and lower(sg.name) like lower(:search)
                            order by sg.name, sg.id
                            """)
                    .parameter("office", office)
                    .parameter("search", search)
                    .firstResult(query.getOffset())
                    .maxResults(query.getLimit())
                    .list();
        } else {
            items = dataManager.load(Styleguide.class)
                    .query("""
                            select sg from editlab_Styleguide sg
                            where sg.office is null
                              and (sg.active is null or sg.active = true)
                              and lower(sg.name) like lower(:search)
                            order by sg.name, sg.id
                            """)
                    .parameter("search", search)
                    .firstResult(query.getOffset())
                    .maxResults(query.getLimit())
                    .list();
        }
        OfficeSettings settings = settingsDc.getItemOrNull();
        if (settings != null && settings.getStyleguides() != null) {
            List<Styleguide> merged = new ArrayList<>(items);
            for (Styleguide attached : settings.getStyleguides()) {
                if (attached != null
                        && merged.stream().noneMatch(sg -> sg.getId().equals(attached.getId()))) {
                    merged.addFirst(attached);
                }
            }
            items = merged;
        }
        return items.stream();
    }

    @Install(to = "dictionariesField", subject = "itemsFetchCallback")
    private Stream<Dictionary> dictionariesFieldItemsFetchCallback(Query<Dictionary, String> query) {
        EditorialOffice office = getEditedEntity();
        boolean officePersisted = office.getId() != null && !entityStates.isNew(office);
        String filter = query.getFilter().orElse("");
        String search = "%" + filter + "%";
        List<Dictionary> items;
        if (officePersisted) {
            items = dataManager.load(Dictionary.class)
                    .query("""
                            select d from editlab_Dictionary d
                            where (d.office is null or d.office = :office)
                              and d.kind in (:glossary, :stopwords)
                              and lower(d.name) like lower(:search)
                            order by d.name, d.id
                            """)
                    .parameter("office", office)
                    .parameter("glossary", DictionaryKind.GLOSSARY.getId())
                    .parameter("stopwords", DictionaryKind.STOPWORDS.getId())
                    .parameter("search", search)
                    .firstResult(query.getOffset())
                    .maxResults(query.getLimit())
                    .list();
        } else {
            items = dataManager.load(Dictionary.class)
                    .query("""
                            select d from editlab_Dictionary d
                            where d.office is null
                              and d.kind in (:glossary, :stopwords)
                              and lower(d.name) like lower(:search)
                            order by d.name, d.id
                            """)
                    .parameter("glossary", DictionaryKind.GLOSSARY.getId())
                    .parameter("stopwords", DictionaryKind.STOPWORDS.getId())
                    .parameter("search", search)
                    .firstResult(query.getOffset())
                    .maxResults(query.getLimit())
                    .list();
        }
        OfficeSettings settings = settingsDc.getItemOrNull();
        if (settings != null && settings.getDictionaries() != null) {
            List<Dictionary> merged = new ArrayList<>(items);
            for (Dictionary attached : settings.getDictionaries()) {
                if (attached != null
                        && merged.stream().noneMatch(d -> d.getId().equals(attached.getId()))) {
                    merged.addFirst(attached);
                }
            }
            items = merged;
        }
        return items.stream();
    }

    private void syncSettingsUiFromEntity() {
        OfficeSettings settings = settingsDc.getItemOrNull();
        if (settings == null) {
            return;
        }
        initialEnabledChecksRaw = settings.getEnabledChecks();
        initialTypographyRulesRaw = settings.getTypographyRules();

        Set<CheckType> displayChecks = resolveDisplayEnabledChecks(initialEnabledChecksRaw);
        initialEnabledChecksDisplay = Set.copyOf(displayChecks);
        enabledChecksGroup.setValue(new LinkedHashSet<>(displayChecks));

        TypographyRulesConfig typography = TypographyRulesConfigParser.parse(initialTypographyRulesRaw, log);
        initialTypographyDisplay = typography;
        typographyQuotesField.setValue(typography.quotesRu());
        typographyDashField.setValue(typography.dash());
        typographyNbspField.setValue(typography.nbsp());
        settingsUiInitialized = true;
    }

    private void applySettingsUiToEntity(OfficeSettings settings) {
        if (!settingsUiInitialized) {
            return;
        }
        settings.setEnabledChecks(serializeEnabledChecks(effectiveEnabledChecksSelection()));

        TypographyRulesConfig currentTypography = new TypographyRulesConfig(
                Boolean.TRUE.equals(typographyQuotesField.getValue()),
                Boolean.TRUE.equals(typographyDashField.getValue()),
                Boolean.TRUE.equals(typographyNbspField.getValue()));
        boolean storedTypographyBlank = initialTypographyRulesRaw == null || initialTypographyRulesRaw.isBlank();
        boolean typographyAllDefaults = currentTypography.equals(new TypographyRulesConfig(true, true, true));
        boolean typographyUnchanged = currentTypography.equals(initialTypographyDisplay);
        boolean keepTypographyBlank = storedTypographyBlank && typographyAllDefaults && typographyUnchanged;
        settings.setTypographyRules(TypographyRulesConfigWriter.serialize(
                currentTypography,
                initialTypographyRulesRaw,
                keepTypographyBlank));
    }

    private Set<CheckType> effectiveEnabledChecksSelection() {
        Collection<CheckType> selectedRaw = enabledChecksGroup.getValue();
        return selectedRaw == null ? new LinkedHashSet<>() : new LinkedHashSet<>(selectedRaw);
    }

    private Set<CheckType> resolveDisplayEnabledChecks(String stored) {
        List<String> parsed = ApiMapperSupport.parseEnabledChecks(stored);
        if (parsed.isEmpty()) {
            return new LinkedHashSet<>(CheckWaveDefaults.MVP_ENABLED_WHEN_UNSET);
        }
        LinkedHashSet<CheckType> result = new LinkedHashSet<>();
        for (CheckType type : CheckType.values()) {
            if (parsed.contains(type.getId())) {
                result.add(type);
            }
        }
        return result;
    }

    private String serializeEnabledChecks(Set<CheckType> selected) {
        if (selected.isEmpty()) {
            return null;
        }
        Set<CheckType> mvp = new LinkedHashSet<>(CheckWaveDefaults.MVP_ENABLED_WHEN_UNSET);
        boolean storedWasBlank = initialEnabledChecksRaw == null || initialEnabledChecksRaw.isBlank();
        boolean selectionMatchesMvp = selected.equals(mvp);
        boolean unchangedFromInitial = selected.equals(initialEnabledChecksDisplay);
        if (storedWasBlank && unchangedFromInitial && selectionMatchesMvp) {
            return null;
        }
        return selected.stream()
                .sorted(java.util.Comparator.comparing(CheckType::ordinal))
                .map(CheckType::getId)
                .collect(Collectors.joining(","));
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