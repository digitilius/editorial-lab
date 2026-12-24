// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.modelconnection;

import com.digitilius.editoriallab.EditorialLabApplication;
import com.digitilius.editoriallab.entity.ModelConnection;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.security.SystemAuthenticator;
import io.jmix.data.PersistenceHints;
import io.jmix.flowui.ViewNavigators;
import io.jmix.flowui.component.combobox.EntityComboBox;
import io.jmix.flowui.kit.component.button.JmixButton;
import online.digitilius.llmconnection.entity.LlmConnection;
import io.jmix.flowui.testassist.FlowuiTestAssistConfiguration;
import io.jmix.flowui.testassist.UiTest;
import io.jmix.flowui.testassist.UiTestUtils;
import online.digitilius.llmconnection.entity.LlmConnection;
import online.digitilius.llmconnection.entity.LlmConnectionPurpose;
import online.digitilius.llmconnection.entity.LlmProviders;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@UiTest
@SpringBootTest(classes = {EditorialLabApplication.class, FlowuiTestAssistConfiguration.class})
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class ModelConnectionViewsUiTest {

    @Autowired
    ViewNavigators viewNavigators;

    @Autowired
    DataManager dataManager;

    @Autowired
    SystemAuthenticator systemAuthenticator;

    @Autowired
    JdbcTemplate jdbcTemplate;

    private final List<ModelConnection> modelConnections = new ArrayList<>();
    private final List<LlmConnection> llmConnections = new ArrayList<>();

    @Test
    void listViewOpensWithCheckConnectionButton() {
        viewNavigators.view(UiTestUtils.getCurrentView(), ModelConnectionListView.class).navigate();

        ModelConnectionListView listView = UiTestUtils.getCurrentView();
        JmixButton checkConnectionButton = UiTestUtils.getComponent(listView, "checkConnectionButton");

        assertThat(checkConnectionButton).isNotNull();
    }

    @Test
    void detailViewUsesLlmConnectionBindingField() {
        LlmConnection freeLlm = trackLlmConnection("ui-bind-llm-" + System.nanoTime());

        viewNavigators.detailView(UiTestUtils.getCurrentView(), ModelConnection.class)
                .newEntity()
                .withViewClass(ModelConnectionDetailView.class)
                .navigate();

        ModelConnectionDetailView detailView = UiTestUtils.getCurrentView();
        @SuppressWarnings("unchecked")
        EntityComboBox<LlmConnection> llmField =
                (EntityComboBox<LlmConnection>) UiTestUtils.getComponent(detailView, "llmConnectionField");
        assertThat(llmField).isNotNull();

        ModelConnection entity = detailView.getEditedEntity();
        entity.setLlmConnection(freeLlm);
        detailView.save();

        ModelConnection saved = dataManager.load(ModelConnection.class)
                .query("select mc from editlab_ModelConnection mc where mc.llmConnection.id = :llmId")
                .parameter("llmId", freeLlm.getId())
                .one();
        modelConnections.add(saved);
        assertThat(saved.getLlmConnection().getId()).isEqualTo(freeLlm.getId());
    }

    @Test
    void detailViewShowsCheckConnectionButtonForSavedConnection() {
        ModelConnection connection = trackPlatformConnection();

        viewNavigators.detailView(UiTestUtils.getCurrentView(), ModelConnection.class)
                .editEntity(connection)
                .withViewClass(ModelConnectionDetailView.class)
                .navigate();

        ModelConnectionDetailView detailView = UiTestUtils.getCurrentView();
        JmixButton checkConnectionButton = UiTestUtils.getComponent(detailView, "checkConnectionButton");

        assertThat(checkConnectionButton).isNotNull();
        assertThat(checkConnectionButton.isVisible()).isTrue();
    }

    @AfterEach
    void tearDown() {
        for (ModelConnection mc : modelConnections) {
            if (mc.getId() == null) {
                continue;
            }
            dataManager.load(ModelConnection.class).id(mc.getId()).optional().ifPresent(loaded -> {
                UUID llmId = loaded.getLlmConnection() != null ? loaded.getLlmConnection().getId() : null;
                dataManager.save(new SaveContext()
                        .removing(loaded)
                        .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
                if (llmId != null) {
                    jdbcTemplate.update("delete from LLM_MODEL_CONNECTION where ID = ?", llmId);
                    systemAuthenticator.runWithSystem(() ->
                            dataManager.load(LlmConnection.class).id(llmId).optional().ifPresent(llm ->
                                    dataManager.save(new SaveContext()
                                            .removing(llm)
                                            .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true))));
                }
            });
        }
        modelConnections.clear();
        llmConnections.clear();
    }

    private LlmConnection trackLlmConnection(String codePrefix) {
        LlmConnection llm = systemAuthenticator.withSystem(() -> {
            LlmConnection connection = dataManager.create(LlmConnection.class);
            connection.setCode(codePrefix);
            connection.setName("UI check LLM");
            connection.setEnabled(true);
            connection.setProvider(LlmProviders.OPENAI_COMPATIBLE);
            connection.setPurpose(LlmConnectionPurpose.CHAT);
            connection.setApiKey("sk-ui-check-not-real");
            connection.setChatModel("gpt-4o-mini");
            return dataManager.save(connection);
        });
        llmConnections.add(llm);
        return llm;
    }

    private ModelConnection trackPlatformConnection() {
        LlmConnection llm = trackLlmConnection("ui-check-llm-" + System.nanoTime());

        ModelConnection modelConnection = dataManager.create(ModelConnection.class);
        modelConnection.setLlmConnection(llm);
        modelConnection.setActive(true);
        modelConnection = dataManager.save(modelConnection);
        modelConnections.add(modelConnection);
        return modelConnection;
    }
}
