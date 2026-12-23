// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.ModelConnection;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.security.SystemAuthenticator;
import io.jmix.data.PersistenceHints;
import online.digitilius.llmconnection.entity.LlmConnection;
import online.digitilius.llmconnection.entity.LlmConnectionPurpose;
import online.digitilius.llmconnection.entity.LlmProviders;
import online.digitilius.llmconnection.runtime.LlmChatResult;
import online.digitilius.llmconnection.runtime.LlmConnectionSnapshot;
import online.digitilius.llmconnection.runtime.LlmUsage;
import online.digitilius.llmconnection.service.LlmConnectionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class ModelConnectionCheckServiceTest {

    private static final String SECRET_KEY = "sk-connection-check-secret-123";

    @Autowired
    ModelConnectionCheckService modelConnectionCheckService;

    @Autowired
    DataManager dataManager;

    @Autowired
    SystemAuthenticator systemAuthenticator;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @MockitoBean
    LlmConnectionService llmConnectionService;

    private final List<EditorialOffice> offices = new ArrayList<>();
    private final List<ModelConnection> modelConnections = new ArrayList<>();
    private final List<LlmConnection> llmConnections = new ArrayList<>();

    @AfterEach
    void tearDown() {
        for (ModelConnection mc : modelConnections) {
            removeModelConnection(mc);
        }
        for (EditorialOffice office : offices) {
            List<UUID> llmIds = jdbcTemplate.queryForList(
                    "select LLM_CONNECTION_ID from EDITLAB_MODEL_CONNECTION where OFFICE_ID = ?",
                    UUID.class, office.getId());
            jdbcTemplate.update("delete from EDITLAB_MODEL_CONNECTION where OFFICE_ID = ?", office.getId());
            for (UUID llmId : llmIds) {
                jdbcTemplate.update("delete from LLM_MODEL_CONNECTION where ID = ?", llmId);
            }
            remove(office);
        }
        for (LlmConnection llm : llmConnections) {
            if (llm.getId() != null) {
                jdbcTemplate.update("delete from LLM_MODEL_CONNECTION where ID = ?", llm.getId());
            }
        }
        systemAuthenticator.runWithSystem(() -> {
            for (LlmConnection llm : llmConnections) {
                if (llm.getId() != null) {
                    dataManager.load(LlmConnection.class).id(llm.getId()).optional().ifPresent(loaded ->
                            dataManager.save(new SaveContext()
                                    .removing(loaded)
                                    .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
                }
            }
        });
        offices.clear();
        modelConnections.clear();
        llmConnections.clear();
    }

    @Test
    void successReturnsModelLatencyAndExcerpt() {
        ModelConnection connection = trackConnection(SECRET_KEY, true, true);
        when(llmConnectionService.chatWithResult(any(LlmConnectionSnapshot.class), isNull(), eq("Reply with the word ok.")))
                .thenReturn(new LlmChatResult("ok", LlmUsage.EMPTY, "gpt-check-model", "code"));

        ModelConnectionCheckResult result = modelConnectionCheckService.check(connection.getId());

        assertThat(result.success()).isTrue();
        assertThat(result.latencyMs()).isGreaterThanOrEqualTo(0L);
        assertThat(result.modelName()).isEqualTo("gpt-check-model");
        assertThat(result.replyExcerpt()).isNotBlank();
        assertThat(result.errorMessage()).isNull();
        assertThat(result.markedInactive()).isFalse();
    }

    @Test
    void failureSanitizesProviderError() {
        ModelConnection connection = trackConnection(SECRET_KEY, true, true);
        when(llmConnectionService.chatWithResult(any(LlmConnectionSnapshot.class), isNull(), eq("Reply with the word ok.")))
                .thenThrow(new RuntimeException("401 Unauthorized: invalid api key " + SECRET_KEY));

        ModelConnectionCheckResult result = modelConnectionCheckService.check(connection.getId());

        assertThat(result.success()).isFalse();
        assertThat(result.errorMessage()).isNotBlank();
        assertThat(result.errorMessage()).doesNotContain(SECRET_KEY);
    }

    @Test
    void missingConnectionReturnsNotFound() {
        ModelConnectionCheckResult result = modelConnectionCheckService.check(UUID.randomUUID());

        assertThat(result.success()).isFalse();
        assertThat(result.errorMessage()).isEqualTo("Подключение не найдено");
    }

    @Test
    void inactiveHostStillChecksAndMarksInactive() {
        ModelConnection connection = trackConnection(SECRET_KEY, false, true);
        when(llmConnectionService.chatWithResult(any(LlmConnectionSnapshot.class), isNull(), eq("Reply with the word ok.")))
                .thenReturn(new LlmChatResult("ok", LlmUsage.EMPTY, "gpt-check-model", "code"));

        ModelConnectionCheckResult result = modelConnectionCheckService.check(connection.getId());

        assertThat(result.success()).isTrue();
        assertThat(result.markedInactive()).isTrue();
    }

    @Test
    void disabledLlmStillChecksAndMarksInactive() {
        ModelConnection connection = trackConnection(SECRET_KEY, true, false);
        when(llmConnectionService.chatWithResult(any(LlmConnectionSnapshot.class), isNull(), eq("Reply with the word ok.")))
                .thenReturn(new LlmChatResult("ok", LlmUsage.EMPTY, "gpt-check-model", "code"));

        ModelConnectionCheckResult result = modelConnectionCheckService.check(connection.getId());

        assertThat(result.success()).isTrue();
        assertThat(result.markedInactive()).isTrue();
    }

    private ModelConnection trackConnection(String apiKey, boolean hostActive, boolean llmEnabled) {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Check office " + System.nanoTime());
        office.setSlug("check-" + System.nanoTime());
        office = dataManager.save(office);
        offices.add(office);

        LlmConnection llm = systemAuthenticator.withSystem(() -> {
            LlmConnection created = dataManager.create(LlmConnection.class);
            created.setCode("check-llm-" + System.nanoTime());
            created.setName("Check LLM");
            created.setEnabled(llmEnabled);
            created.setProvider(LlmProviders.OPENAI_COMPATIBLE);
            created.setPurpose(LlmConnectionPurpose.CHAT);
            created.setApiKey(apiKey);
            created.setChatModel("gpt-4o-mini");
            return dataManager.save(created);
        });
        llmConnections.add(llm);

        ModelConnection mc = dataManager.create(ModelConnection.class);
        mc.setOffice(office);
        mc.setLlmConnection(llm);
        mc.setActive(hostActive);
        mc = dataManager.save(mc);
        modelConnections.add(mc);
        return mc;
    }

    private void removeModelConnection(ModelConnection mc) {
        if (mc == null || mc.getId() == null) {
            return;
        }
        ModelConnection loaded = dataManager.load(ModelConnection.class).id(mc.getId()).optional().orElse(null);
        if (loaded == null) {
            return;
        }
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
    }

    private void remove(Object entity) {
        if (entity instanceof com.digitilius.editoriallab.entity.BasicEntity basic && basic.getId() != null) {
            dataManager.load(entity.getClass()).id(basic.getId()).optional().ifPresent(loaded ->
                    dataManager.save(new SaveContext()
                            .removing(loaded)
                            .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
        }
    }
}
