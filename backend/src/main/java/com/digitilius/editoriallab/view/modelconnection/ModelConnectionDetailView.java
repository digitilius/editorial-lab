// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.modelconnection;

import com.digitilius.editoriallab.entity.ModelConnection;
import com.digitilius.editoriallab.service.LlmProviderDataResidency;
import com.digitilius.editoriallab.service.ModelConnectionAdminSaveCommand;
import com.digitilius.editoriallab.service.ModelConnectionCheckResult;
import com.digitilius.editoriallab.service.ModelConnectionCheckService;
import com.digitilius.editoriallab.service.ModelConnectionReadModel;
import com.digitilius.editoriallab.service.ModelConnectionService;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.component.AbstractField;
import com.vaadin.flow.component.ClickEvent;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.textfield.PasswordField;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.router.Route;
import io.jmix.core.DataManager;
import io.jmix.core.EntityStates;
import io.jmix.core.FetchPlan;
import io.jmix.flowui.Notifications;
import io.jmix.flowui.component.checkbox.JmixCheckbox;
import io.jmix.flowui.component.textfield.TypedTextField;
import io.jmix.flowui.kit.component.button.JmixButton;
import io.jmix.flowui.view.EditedEntityContainer;
import io.jmix.flowui.view.MessageBundle;
import io.jmix.flowui.view.StandardDetailView;
import io.jmix.flowui.view.StandardDetailView.BeforeSaveEvent;
import io.jmix.flowui.view.Subscribe;
import io.jmix.flowui.view.ViewComponent;
import io.jmix.flowui.view.ViewController;
import io.jmix.flowui.view.ViewDescriptor;
import online.digitilius.llmconnection.entity.LlmProviders;
import online.digitilius.llmconnection.runtime.LlmProviderRegistry;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.UUID;

@Route(value = "model-connections/:id", layout = MainView.class)
@ViewController(id = "editlab_ModelConnection.detail")
@ViewDescriptor(path = "model-connection-detail-view.xml")
@EditedEntityContainer("modelConnectionDc")
public class ModelConnectionDetailView extends StandardDetailView<ModelConnection> {

    @Autowired
    private ModelConnectionCheckService modelConnectionCheckService;
    @Autowired
    private ModelConnectionService modelConnectionService;
    @Autowired
    private Notifications notifications;
    @Autowired
    private LlmProviderRegistry providerRegistry;
    @Autowired
    private DataManager dataManager;
    @Autowired
    private EntityStates entityStates;

    @ViewComponent
    private MessageBundle messageBundle;
    @ViewComponent
    private ComboBox<String> providerField;
    @ViewComponent
    private TypedTextField<String> chatModelField;
    @ViewComponent
    private TypedTextField<String> baseUrlField;
    @ViewComponent
    private JmixCheckbox llmEnabledField;
    @ViewComponent
    private PasswordField apiKeyField;
    @ViewComponent
    private TextField dataLeavesRussiaField;
    @ViewComponent
    private JmixButton checkConnectionButton;

    @Subscribe
    public void onInit(final InitEvent event) {
        providerField.setItems(providerRegistry.providerIds());
    }

    @Subscribe
    public void onInitEntity(final InitEntityEvent<ModelConnection> event) {
        event.getEntity().setActive(true);
        event.getEntity().setSupportsWebSearch(false);
        providerField.setValue(LlmProviders.OPENAI_COMPATIBLE);
        llmEnabledField.setValue(true);
        refreshDataResidencyHint(providerField.getValue());
    }

    @Subscribe
    public void onBeforeShow(final BeforeShowEvent event) {
        checkConnectionButton.setVisible(!entityStates.isNew(getEditedEntity()));
        if (!entityStates.isNew(getEditedEntity())) {
            ModelConnectionReadModel read = modelConnectionService.getForAdmin(getEditedEntity().getId());
            providerField.setValue(read.provider());
            chatModelField.setValue(read.model());
            baseUrlField.setValue(read.baseUrl() != null ? read.baseUrl() : "");
            var llm = getEditedEntity().getLlmConnection();
            llmEnabledField.setValue(llm != null && Boolean.TRUE.equals(llm.getEnabled()));
            apiKeyField.clear();
            apiKeyField.setPlaceholder(read.apiKeyMasked());
            refreshDataResidencyHint(read.provider());
        }
    }

    @Subscribe("checkConnectionButton")
    public void onCheckConnectionButtonClick(final ClickEvent<JmixButton> event) {
        showCheckResult(modelConnectionCheckService.check(getEditedEntity().getId()));
    }

    @Subscribe("providerField")
    public void onProviderFieldValueChange(final AbstractField.ComponentValueChangeEvent<ComboBox<String>, String> event) {
        refreshDataResidencyHint(event.getValue());
    }

    @Subscribe
    public void onBeforeSave(final BeforeSaveEvent event) {
        ModelConnection entity = getEditedEntity();
        UUID officeId = entity.getOffice() != null ? entity.getOffice().getId() : null;
        boolean active = Boolean.TRUE.equals(entity.getActive());
        boolean supportsWebSearch = Boolean.TRUE.equals(entity.getSupportsWebSearch());
        boolean llmEnabled = Boolean.TRUE.equals(llmEnabledField.getValue());

        ModelConnectionAdminSaveCommand command = new ModelConnectionAdminSaveCommand(
                officeId,
                requireText(providerField.getValue(), "provider"),
                requireText(chatModelField.getValue(), "model"),
                emptyToNull(baseUrlField.getValue()),
                emptyToNull(apiKeyField.getValue()),
                active,
                supportsWebSearch,
                llmEnabled);

        ModelConnectionReadModel saved = modelConnectionService.saveForAdmin(
                entityStates.isNew(entity) ? null : entity.getId(),
                command);

        ModelConnection fresh = dataManager.load(ModelConnection.class)
                .id(saved.id())
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE)
                        .add("office", FetchPlan.BASE)
                        .add("llmConnection", FetchPlan.BASE))
                .one();
        getViewData().getDataContext().merge(fresh);
        event.preventSave();
    }

    private void refreshDataResidencyHint(String providerId) {
        boolean leaves = LlmProviderDataResidency.dataLeavesRussia(providerId);
        dataLeavesRussiaField.setValue(messageBundle.getMessage(
                leaves ? "dataLeavesRussia.foreign" : "dataLeavesRussia.domestic"));
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.trim();
    }

    private static String emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private void showCheckResult(ModelConnectionCheckResult result) {
        if (result.success()) {
            notifications.create(messageBundle.formatMessage(
                            "checkConnection.success",
                            result.modelName() != null ? result.modelName() : "—", result.latencyMs()))
                    .withType(Notifications.Type.SUCCESS)
                    .show();
            if (result.markedInactive()) {
                notifications.create(messageBundle.getMessage("checkConnection.inactiveWarning"))
                        .withType(Notifications.Type.WARNING)
                        .show();
            }
        } else {
            notifications.create(messageBundle.formatMessage(
                            "checkConnection.failure", result.errorMessage()))
                    .withType(Notifications.Type.ERROR)
                    .show();
        }
    }
}
