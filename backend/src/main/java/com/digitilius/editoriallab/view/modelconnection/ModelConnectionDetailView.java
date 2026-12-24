// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.modelconnection;

import com.digitilius.editoriallab.entity.ModelConnection;
import com.digitilius.editoriallab.service.ModelConnectionCheckResult;
import com.digitilius.editoriallab.service.ModelConnectionCheckService;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.component.AbstractField;
import com.vaadin.flow.component.ClickEvent;
import com.vaadin.flow.data.provider.Query;
import com.vaadin.flow.router.Route;
import io.jmix.core.DataManager;
import io.jmix.core.EntityStates;
import io.jmix.flowui.Notifications;
import io.jmix.flowui.component.combobox.EntityComboBox;
import io.jmix.flowui.component.textfield.TypedTextField;
import io.jmix.flowui.kit.component.button.JmixButton;
import io.jmix.flowui.view.*;
import online.digitilius.llmconnection.entity.LlmConnection;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

@Route(value = "model-connections/:id", layout = MainView.class)
@ViewController(id = "editlab_ModelConnection.detail")
@ViewDescriptor(path = "model-connection-detail-view.xml")
@EditedEntityContainer("modelConnectionDc")
public class ModelConnectionDetailView extends StandardDetailView<ModelConnection> {

    @Autowired
    private ModelConnectionCheckService modelConnectionCheckService;
    @Autowired
    private Notifications notifications;
    @Autowired
    private DataManager dataManager;
    @Autowired
    private EntityStates entityStates;

    @ViewComponent
    private MessageBundle messageBundle;
    @ViewComponent
    private EntityComboBox<LlmConnection> llmConnectionField;
    @ViewComponent
    private TypedTextField<String> llmProviderField;
    @ViewComponent
    private TypedTextField<String> llmModelField;
    @ViewComponent
    private JmixButton checkConnectionButton;

    @Subscribe
    public void onInitEntity(final InitEntityEvent<ModelConnection> event) {
        event.getEntity().setActive(true);
        event.getEntity().setSupportsWebSearch(false);
    }

    @Subscribe
    public void onBeforeShow(final BeforeShowEvent event) {
        checkConnectionButton.setVisible(!entityStates.isNew(getEditedEntity()));
        refreshLlmSummary(getEditedEntity().getLlmConnection());
    }

    @Subscribe("llmConnectionField")
    public void onLlmConnectionFieldValueChange(
            final AbstractField.ComponentValueChangeEvent<EntityComboBox<LlmConnection>, LlmConnection> event) {
        refreshLlmSummary(event.getValue());
    }

    @Subscribe
    public void onValidation(final ValidationEvent event) {
        if (getEditedEntity().getLlmConnection() == null) {
            event.getErrors().add(messageBundle.getMessage("llmConnectionRequired"));
        }
    }

    @Subscribe("checkConnectionButton")
    public void onCheckConnectionButtonClick(final ClickEvent<JmixButton> event) {
        showCheckResult(modelConnectionCheckService.check(getEditedEntity().getId()));
    }

    @Install(to = "llmConnectionField", subject = "itemsFetchCallback")
    private Stream<LlmConnection> llmConnectionFieldItemsFetchCallback(Query<LlmConnection, String> query) {
        UUID currentModelId = entityStates.isNew(getEditedEntity()) ? null : getEditedEntity().getId();
        String filter = query.getFilter().orElse("");
        String search = "%" + filter + "%";
        List<LlmConnection> items = dataManager.load(LlmConnection.class)
                .query("""
                        select l from dllm_LlmConnection l
                        where l not in (
                            select mc.llmConnection from editlab_ModelConnection mc
                            where mc.llmConnection is not null
                              and (:currentId is null or mc.id <> :currentId)
                        )
                          and lower(l.name) like lower(:search)
                        order by l.name
                        """)
                .parameter("currentId", currentModelId)
                .parameter("search", search)
                .firstResult(query.getOffset())
                .maxResults(query.getLimit())
                .list();
        LlmConnection selected = getEditedEntity().getLlmConnection();
        if (selected != null && items.stream().noneMatch(l -> l.getId().equals(selected.getId()))) {
            items = new java.util.ArrayList<>(items);
            items.addFirst(selected);
        }
        return items.stream();
    }

    private void refreshLlmSummary(LlmConnection llm) {
        if (llm == null) {
            llmProviderField.clear();
            llmModelField.clear();
            return;
        }
        llmProviderField.setValue(llm.getProvider() != null ? llm.getProvider() : "");
        llmModelField.setValue(llm.getChatModel() != null ? llm.getChatModel() : "");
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
